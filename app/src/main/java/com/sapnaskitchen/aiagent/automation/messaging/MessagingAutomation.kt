package com.sapnaskitchen.aiagent.automation.messaging

import com.sapnaskitchen.aiagent.automation.OwnerNotifier
import com.sapnaskitchen.aiagent.automation.sha256
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AttachmentKind
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.MenuDocumentKind
import com.sapnaskitchen.aiagent.domain.model.MessageTemplates
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.whatsapp.HandoffKind
import com.sapnaskitchen.aiagent.integrations.whatsapp.ManualSendHandoff
import com.sapnaskitchen.aiagent.integrations.whatsapp.OutgoingMedia
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Deterministic menu-request detection in English, Hindi, Gujarati and Hinglish. No AI call, no cost. */
object MenuIntentDetector {
    private val phrases = listOf(
        // English
        "menu", "menus", "what do you have", "what's available", "whats available", "what is available", "what are you serving",
        "today's special", "todays special", "today special", "food list", "dish list", "list of dishes", "what can i order",
        "send me the list", "what's cooking", "whats cooking",
        // Hinglish
        "menu bhejo", "menu bhej", "menu dikhao", "kya hai aaj", "aaj kya hai", "aaj kya bana", "kya milega", "kya mil raha",
        "khane me kya", "khane mein kya", "kya kya hai", "list bhejo",
        // Hindi (Devanagari)
        "मेनू", "मेन्यू", "मीनू", "आज क्या है", "क्या मिलेगा", "खाने में क्या", "क्या बना है", "क्या क्या है",
        // Gujarati (script + romanised)
        "મેનુ", "મેન્યુ", "મેનૂ", "આજે શું છે", "શું મળશે", "શું બનાવ્યું", "જમવામાં શું",
        "su che aaj", "aaje shu che", "aaje su che", "shu male", "su male", "shu banavyu",
    )
    private val asciiWord = Regex("[a-z]")

    fun isMenuRequest(text: String): Boolean {
        val t = " " + text.lowercase().replace(Regex("[\\p{Punct}&&[^']]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        return phrases.any { p ->
            // Latin phrases must match whole words ("menu" in "menu?" yes, in "menuitem" no). Indic scripts match as substrings.
            if (asciiWord.containsMatchIn(p)) t.contains(" $p ") else t.contains(p)
        }
    }
}

sealed interface AutomationOutcome {
    data class Done(val message: AutoMessage) : AutomationOutcome
    data class Skipped(val reason: String) : AutomationOutcome
}

/** Schedules a background retry for when the phone is back online. */
fun interface RetryScheduler {
    fun scheduleNetworkRetry()
}

/**
 * The three WhatsApp automations. Every message:
 *  - is addressed only to the phone number of the conversation or order that triggered it,
 *  - is recorded once in the history (unique dedupe key),
 *  - is PREPARED (status READY) and offered to the owner; the app never sends it. The owner opens the customer's
 *    WhatsApp Business chat with the text pre-filled and taps Send (status HANDED_OFF once opened),
 *  - is marked FAILED with the real reason (missing file, expired QR) and the owner is alerted.
 * Nothing here marks an order paid or books a delivery. No Meta / Cloud API credentials are used.
 */
@Singleton
class MessagingAutomation @Inject constructor(
    private val repo: MessagingRepository,
    private val handoff: ManualSendHandoff,
    private val settings: SettingsRepository,
    private val orders: OrderRepository,
    private val conversations: ConversationRepository,
    private val events: EventRepository,
    private val audit: AuditRepository,
    private val notifier: OwnerNotifier,
    private val retryScheduler: RetryScheduler,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    // ---------------- F1: menu auto-reply ----------------

    /** Called for every stored (non-duplicate) incoming customer message. [messageKey] identifies that message. */
    suspend fun onIncomingCustomerMessage(conversationId: Long, text: String, messageKey: String): AutomationOutcome {
        val cfg = settings.settings.first().messaging
        if (!cfg.menuAutoReplyEnabled) return AutomationOutcome.Skipped("Menu auto-reply is off")
        if (!MenuIntentDetector.isMenuRequest(text)) return AutomationOutcome.Skipped("Not a menu request")
        val conv = conversations.getConversation(conversationId) ?: return AutomationOutcome.Skipped("Chat not found")
        val phone = PhoneValidator.normalizeIndianMobile(conv.customerPhone)
        if (phone == null) {
            alertOnce("menu-nophone:$conversationId", "Menu not sent", "${conv.customerName} asked for the menu but their WhatsApp number is not known. Link the number in Inbox.")
            return AutomationOutcome.Skipped("Customer number unknown")
        }
        val now = clock.now()
        repo.lastSent(AutoMessageType.MENU_SENT, phone)?.createdAt?.let { last ->
            if (now - last < cfg.menuCooldownMinutes * 60_000L) return AutomationOutcome.Skipped("Menu already sent to this customer recently")
        }
        return queueAndSend(
            AutoMessageType.MENU_SENT, phone, conv.customerName, null, null, conversationId,
            render(cfg.menuTemplate, conv.customerName), AttachmentKind.MENU_DOCUMENT, "menu:$messageKey",
        )
    }

    /** Owner pressed "Send menu" for a chat. */
    suspend fun sendMenuManually(conversationId: Long): AutomationOutcome {
        val conv = conversations.getConversation(conversationId) ?: return AutomationOutcome.Skipped("Chat not found")
        val phone = PhoneValidator.normalizeIndianMobile(conv.customerPhone) ?: return AutomationOutcome.Skipped("This chat has no valid WhatsApp number")
        val cfg = settings.settings.first().messaging
        return queueAndSend(
            AutoMessageType.MENU_SENT, phone, conv.customerName, null, null, conversationId,
            render(cfg.menuTemplate, conv.customerName), AttachmentKind.MENU_DOCUMENT, "menu-manual:$conversationId:${clock.now()}",
        )
    }

    // ---------------- F3: payment QR on genuine confirmation ----------------

    /**
     * Called for orders that reached CONFIRMED through the order engine (customer confirmation recorded, and owner
     * approval where required). A casual "okay" never gets here: it does not create or confirm an order.
     */
    suspend fun onOrderConfirmed(order: Order): AutomationOutcome {
        val cfg = settings.settings.first().messaging
        if (!cfg.paymentQrAutoSendEnabled) return AutomationOutcome.Skipped("Payment QR auto-send is off")
        val confirmedAt = order.confirmedAt ?: return AutomationOutcome.Skipped("Order is not confirmed")
        if (order.customerConfirmedAt == null) return AutomationOutcome.Skipped("Customer has not confirmed")
        if (order.status == OrderStatus.CANCELLED) return AutomationOutcome.Skipped("Order cancelled")
        if (confirmedAt < cfg.paymentQrEnabledAt) return AutomationOutcome.Skipped("Confirmed before the automation was turned on")
        return sendQr(order, "qr:${order.id}")
    }

    suspend fun resendQrManually(orderId: Long): AutomationOutcome {
        val order = orders.getOrder(orderId) ?: return AutomationOutcome.Skipped("Order not found")
        if (order.status == OrderStatus.CANCELLED) return AutomationOutcome.Skipped("Order is cancelled")
        return sendQr(order, "qr-manual:${order.id}:${clock.now()}")
    }

    private suspend fun sendQr(order: Order, key: String): AutomationOutcome {
        val phone = PhoneValidator.normalizeIndianMobile(order.customerPhone) ?: return AutomationOutcome.Skipped("Order has no valid WhatsApp number")
        val owner = settings.settings.first()
        val text = MessageTemplates.render(
            owner.messaging.paymentQrTemplate,
            MessageTemplates.values(order.customerName, owner.businessName, order.orderNumber, formatRupees(order.totalPaise)),
        )
        return queueAndSend(AutoMessageType.PAYMENT_QR_SENT, phone, order.customerName, order.id, order.orderNumber, order.conversationId,
            text, AttachmentKind.PAYMENT_QR, key)
    }

    // ---------------- F4: Porter tracking link ----------------

    /** Called whenever an order's latest booking is BOOKED / PICKED_UP. Only a real tracking URL is ever sent. */
    suspend fun onBookingUpdated(order: Order): AutomationOutcome {
        val cfg = settings.settings.first().messaging
        if (!cfg.trackingLinkAutoSendEnabled) return AutomationOutcome.Skipped("Tracking link auto-send is off")
        val d = order.delivery ?: return AutomationOutcome.Skipped("No booking")
        if (d.status != DeliveryStatus.BOOKED && d.status != DeliveryStatus.PICKED_UP) return AutomationOutcome.Skipped("Booking not successful")
        if ((d.bookedAt ?: d.updatedAt) < cfg.trackingEnabledAt) return AutomationOutcome.Skipped("Booked before the automation was turned on")
        val url = d.trackingUrl?.let(TrackingUrls::normalize)
        if (url == null) {
            alertOnce("notrack:${order.id}:${d.attempt}", "No tracking link for ${order.orderNumber}",
                "The Porter booking has no tracking link, so the customer was not sent one. Add the link from the Porter app on the order screen.")
            return AutomationOutcome.Skipped("Booking has no tracking URL")
        }
        return sendTracking(order, url, "track:${order.id}:${sha256(url).take(16)}")
    }

    suspend fun resendTrackingManually(orderId: Long): AutomationOutcome {
        val order = orders.getOrder(orderId) ?: return AutomationOutcome.Skipped("Order not found")
        val d = order.delivery
        if (d == null || (d.status != DeliveryStatus.BOOKED && d.status != DeliveryStatus.PICKED_UP)) {
            return AutomationOutcome.Skipped("No successful booking for this order")
        }
        val url = d.trackingUrl?.let(TrackingUrls::normalize) ?: return AutomationOutcome.Skipped("This booking has no tracking link")
        return sendTracking(order, url, "track-manual:${order.id}:${clock.now()}")
    }

    private suspend fun sendTracking(order: Order, url: String, key: String): AutomationOutcome {
        val phone = PhoneValidator.normalizeIndianMobile(order.customerPhone) ?: return AutomationOutcome.Skipped("Order has no valid WhatsApp number")
        val owner = settings.settings.first()
        val text = MessageTemplates.render(owner.messaging.trackingTemplate,
            MessageTemplates.values(order.customerName, owner.businessName, order.orderNumber, formatRupees(order.totalPaise), url))
        return queueAndSend(AutoMessageType.TRACKING_LINK_SENT, phone, order.customerName, order.id, order.orderNumber, order.conversationId,
            text, AttachmentKind.NONE, key)
    }

    // ---------------- outbox ----------------

    private suspend fun queueAndSend(
        type: AutoMessageType, phone: String, name: String, orderId: Long?, orderNumber: String?, conversationId: Long?,
        content: String, attachment: AttachmentKind, key: String,
    ): AutomationOutcome = mutex.withLock {
        val now = clock.now()
        val draft = AutoMessage(
            type = type, customerPhone = phone, customerName = name, orderId = orderId, orderNumber = orderNumber,
            conversationId = conversationId, content = content, attachmentKind = attachment, attachmentId = null, dedupeKey = key,
            status = AutoMessageStatus.PENDING, error = null, retryCount = 0, createdAt = now, updatedAt = now, sentAt = null,
            providerMessageId = null,
        )
        val id = repo.insertMessage(draft) ?: return AutomationOutcome.Skipped("Already handled (duplicate event)")
        AutomationOutcome.Done(deliver(draft.copy(id = id), isRetry = false))
    }

    /** Owner pressed Retry / Prepare again. A legacy SENT row is never prepared again. */
    suspend fun retry(messageId: Long): AutomationOutcome = mutex.withLock {
        val m = repo.getMessage(messageId) ?: return AutomationOutcome.Skipped("Message not found")
        if (m.status == AutoMessageStatus.SENT) return AutomationOutcome.Skipped("Already sent")
        AutomationOutcome.Done(deliver(m, isRetry = true))
    }

    /**
     * The owner tapped the message: returns what to open in WhatsApp, re-checked NOW (number still valid, file still
     * active and unexpired). Returns null with an alert when it must not be opened.
     */
    suspend fun prepareHandoff(messageId: Long): HandoffTarget? = mutex.withLock {
        val m = repo.getMessage(messageId) ?: return null
        if (m.status == AutoMessageStatus.SENT) return null
        val phone = PhoneValidator.normalizeIndianMobile(m.customerPhone)
        if (phone == null || phone != m.customerPhone) {
            notifier.alert("Not opened in WhatsApp", "${m.type.label} for ${m.customerName}: the customer's number is not valid.")
            return null
        }
        val (media, attachmentId, problem) = resolveAttachment(m)
        if (problem != null) {
            finish(m, problem, attachmentId)
            return null
        }
        HandoffTarget(phone, m.customerName, m.content, media)
    }

    /** WhatsApp was opened with the message pre-filled. The owner still taps Send; delivery is not confirmed. */
    suspend fun markHandedOff(messageId: Long) = mutex.withLock {
        val m = repo.getMessage(messageId) ?: return@withLock
        if (m.status == AutoMessageStatus.SENT) return@withLock
        val now = clock.now()
        repo.updateMessage(m.copy(status = AutoMessageStatus.HANDED_OFF, error = null, updatedAt = now, sentAt = m.sentAt ?: now))
        audit.log(AuditCategory.AUTOMATION, "${m.type.label} opened in WhatsApp", "${m.customerName} (…${m.customerPhone.takeLast(4)}) · sending not confirmed")
    }

    /** Messages left PENDING (e.g. app killed mid-way, or rows from the old Cloud API build): prepared for the owner. */
    suspend fun retryPending(): Int = mutex.withLock {
        var sent = 0
        for (m in repo.retryable()) {
            if (m.retryCount >= MAX_AUTO_RETRIES) continue
            if (deliver(m, isRetry = true).status == AutoMessageStatus.READY) sent++
        }
        sent
    }

    private suspend fun deliver(m0: AutoMessage, isRetry: Boolean): AutoMessage {
        var m = m0
        if (isRetry) {
            m = m.copy(status = AutoMessageStatus.RETRYING, retryCount = m.retryCount + 1, updatedAt = clock.now())
            repo.updateMessage(m)
        }
        // Attachments are resolved now, so a replaced/deleted/expired file is never sent.
        val (media, attachmentId, problem) = resolveAttachment(m)
        if (problem != null) return finish(m, problem, attachmentId)
        val now = clock.now()
        val ready = m.copy(status = AutoMessageStatus.READY, error = null, updatedAt = now, attachmentId = attachmentId ?: m.attachmentId,
            networkError = false)
        repo.updateMessage(ready)
        val who = "${m.customerName} (…${m.customerPhone.takeLast(4)})"
        audit.log(AuditCategory.AUTOMATION, "${m.type.label} ready to send", "$who${m.orderNumber?.let { " · $it" }.orEmpty()}")
        runCatching { handoff.offer(HandoffKind.AUTO_MESSAGE, m.id, m.customerName, "${m.type.label} ready for ${m.customerName}",
            "Tap to open their WhatsApp Business chat with the message filled in. You press Send.") }
        return ready
    }

    /** Not prepared: recorded as FAILED with the reason, and the owner is alerted immediately. */
    private suspend fun finish(m: AutoMessage, problem: String, attachmentId: Long?): AutoMessage {
        val now = clock.now()
        val updated = m.copy(status = AutoMessageStatus.FAILED, error = problem, updatedAt = now, attachmentId = attachmentId ?: m.attachmentId,
            networkError = false)
        repo.updateMessage(updated)
        val who = "${m.customerName} (…${m.customerPhone.takeLast(4)})"
        audit.log(AuditCategory.AUTOMATION, "${m.type.label}: not prepared", "$who · $problem")
        notifier.alert("WhatsApp message not prepared", "${m.type.label} for $who: $problem")
        return updated
    }

    private data class Resolved(val media: OutgoingMedia?, val id: Long?, val problem: String?)

    private suspend fun resolveAttachment(m: AutoMessage): Resolved = when (m.attachmentKind) {
        AttachmentKind.NONE -> Resolved(null, null, null)
        AttachmentKind.MENU_DOCUMENT -> {
            val doc = repo.activeMenuDocument()
            val bytes = doc?.let { repo.readMenuFile(it) }
            when {
                doc == null -> Resolved(null, null, "No active menu uploaded. Upload one in Message automation → Menu.")
                bytes == null -> Resolved(null, doc.id, "The active menu file is missing from storage. Upload it again.")
                else -> Resolved(
                    OutgoingMedia(bytes, doc.mimeType, safeFileName(doc.title, doc.kind == MenuDocumentKind.PDF), asDocument = doc.kind == MenuDocumentKind.PDF),
                    doc.id, null,
                )
            }
        }
        AttachmentKind.PAYMENT_QR -> {
            val qr = repo.activeQr()
            val bytes = qr?.let { repo.readQrFile(it) }
            when {
                qr == null -> Resolved(null, null, "No active payment QR. Upload or activate one in Message automation → Payment QR.")
                qr.isExpired(clock.now()) -> Resolved(null, qr.id, "The active payment QR \"${qr.label}\" has expired. Update it before sending.")
                bytes == null -> Resolved(null, qr.id, "The payment QR image is missing from storage. Upload it again.")
                else -> Resolved(OutgoingMedia(bytes, qr.mimeType, "payment-qr.${if (qr.mimeType == "image/png") "png" else "jpg"}", asDocument = false), qr.id, null)
            }
        }
    }

    private fun safeFileName(title: String, pdf: Boolean): String =
        title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "Menu" }.take(40) + if (pdf) ".pdf" else ".jpg"

    private suspend fun render(template: String, name: String): String {
        val owner = settings.settings.first()
        return MessageTemplates.render(template, MessageTemplates.values(name, owner.businessName))
    }

    private suspend fun alertOnce(key: String, title: String, text: String) {
        if (events.recordAutomationEvent("AUTOMATION_ALERT", key, text) != null) {
            notifier.alert(title, text)
            audit.log(AuditCategory.AUTOMATION, title, text)
        }
    }

    companion object {
        const val MAX_AUTO_RETRIES = 5
    }
}

/** What to open in WhatsApp Business for the owner. */
class HandoffTarget(val phoneE164: String, val customerName: String, val text: String, val media: OutgoingMedia?)

object TrackingUrls {
    /** Accepts only an https URL (the link shared from the Porter booking). Returns null for anything else. */
    fun normalize(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || t.length > 500 || t.any { it.isWhitespace() }) return null
        val uri = runCatching { java.net.URI(t) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) return null
        return t
    }

    /** Pulls the first https link out of text the owner pasted (e.g. Porter's "Track your order: https://…" share text). */
    fun extract(text: String): String? = Regex("https://\\S+").find(text)?.value?.trimEnd('.', ',', ')', ']')?.let(::normalize)
}
