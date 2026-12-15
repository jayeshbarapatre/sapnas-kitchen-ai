package com.sapnaskitchen.aiagent.automation.whatsapp

import com.sapnaskitchen.aiagent.automation.AutoBookOutcome
import com.sapnaskitchen.aiagent.automation.AutoPorterBooker
import com.sapnaskitchen.aiagent.automation.InboxProcessor
import com.sapnaskitchen.aiagent.automation.InboxResult
import com.sapnaskitchen.aiagent.automation.IncomingMessage
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenEventType
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppCloudClient
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppSendResult
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Official Meta WhatsApp Cloud API Webhook Processor & Sandbox Event Runner.
 * - Parses standard `entry[].changes[].value.messages[]` and `statuses[]` payloads.
 * - Deduplicates webhook retries by `wamid`.
 * - Dispatches Chef WhatsApp actions (`ACCEPT`, `PREPARING`, `READY`) with OrderLifecycle + Porter + Payment QR hooks.
 * - Dispatches Customer messages into AI / Takeover / Order Confirmation flow.
 */
@Singleton
class WhatsAppWebhookProcessor @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val inboxProcessor: InboxProcessor,
    private val orders: OrderRepository,
    private val conversations: ConversationRepository,
    private val lifecycle: OrderLifecycle,
    private val events: EventRepository,
    private val audit: AuditRepository,
    private val notifications: OwnerNotificationEngine,
    private val takeover: TakeoverCoordinator,
    private val autoPorterBooker: AutoPorterBooker,
    private val paymentWorkflow: PaymentWorkflowUseCases,
    private val cloudClient: WhatsAppCloudClient,
    private val clock: Clock,
    private val chefCommands: ChefCommandHandler,
) {
    sealed interface WebhookProcessResult {
        data class Processed(val messagesHandled: Int, val summaries: List<String>) : WebhookProcessResult
        data class DuplicateIgnored(val eventId: String) : WebhookProcessResult
        data class Failed(val reason: String) : WebhookProcessResult
    }

    suspend fun processWebhookPayload(rawJson: String, sandboxMode: Boolean = true): WebhookProcessResult {
        val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return WebhookProcessResult.Failed("Invalid WhatsApp webhook JSON.")

        val entries = root["entry"]?.jsonArray ?: return WebhookProcessResult.Failed("Missing webhook 'entry' array.")
        val owner = settingsRepository.settings.first()
        val summaries = mutableListOf<String>()
        var handled = 0

        for (entryEl in entries) {
            val changes = entryEl.jsonObject["changes"]?.jsonArray ?: continue
            for (changeEl in changes) {
                val value = changeEl.jsonObject["value"]?.jsonObject ?: continue
                val contacts = value["contacts"]?.jsonArray.orEmpty().associate { c ->
                    val obj = c.jsonObject
                    val waId = obj["wa_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = obj["profile"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    waId to name
                }

                // Process delivery statuses (e.g. failed WhatsApp API sends)
                value["statuses"]?.jsonArray?.forEach { stEl ->
                    val st = stEl.jsonObject
                    val statusVal = st["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val wamid = st["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val recipient = st["recipient_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (statusVal.equals("failed", ignoreCase = true)) {
                        val errMsg = st["errors"]?.jsonArray?.firstOrNull()?.jsonObject?.get("title")?.jsonPrimitive?.contentOrNull
                            ?: "WhatsApp delivery failed for $recipient"
                        audit.log(AuditCategory.AUTOMATION, "WhatsApp webhook status FAILED", "$recipient ($wamid): $errMsg")
                        PhoneValidator.normalizeIndianMobile(recipient)?.let { phone ->
                            conversations.findByPhone(phone)?.let { conv ->
                                takeover.triggerTakeover(
                                    conversationId = conv.id,
                                    reason = TakeoverReason.WHATSAPP_API_FAILURE,
                                    reasonDetail = errMsg,
                                    lastCustomerMessage = conv.lastMessagePreview,
                                    lastCompletedStep = "WhatsApp delivery attempt ($wamid)",
                                    requiredAction = "Message customer manually on WhatsApp or check Meta Cloud API status",
                                    incidentKey = "wa-fail:$wamid",
                                    isSystemError = true,
                                )
                            }
                        }
                    }
                }

                val messages = value["messages"]?.jsonArray ?: continue
                for (msgEl in messages) {
                    val m = msgEl.jsonObject
                    val wamid = m["id"]?.jsonPrimitive?.contentOrNull ?: "wh-${clock.now()}-${handled}"
                    val dedupeKey = "wa-webhook:$wamid"
                    val eventRow = events.recordAutomationEvent("WHATSAPP_WEBHOOK", dedupeKey, "Incoming webhook $wamid")
                    if (eventRow == null) {
                        summaries += "Duplicate webhook $wamid ignored"
                        continue
                    }

                    val fromRaw = m["from"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val fromPhone = PhoneValidator.normalizeIndianMobile(fromRaw) ?: fromRaw
                    val ts = (m["timestamp"]?.jsonPrimitive?.longOrNull ?: (clock.now() / 1000L)) * 1000L
                    val textBody = extractMessageText(m)
                    val contactName = contacts[fromRaw].orEmpty().ifBlank { fromPhone }

                    val opPhone = PhoneValidator.normalizeIndianMobile(owner.operatorNumber)
                    if (opPhone != null && fromPhone == opPhone) {
                        val summary = handleChefWebhookCommand(textBody, sandboxMode)
                        events.updateAutomationEvent(eventRow, AutomationEventStatus.PROCESSED, summary)
                        summaries += "Chef ($fromPhone): $summary"
                        handled++
                        continue
                    }

                    // Route customer WhatsApp message through InboxProcessor
                    val convId = conversations.findOrCreate(fromPhone, contactName)
                    val res = inboxProcessor.process(
                        IncomingMessage(
                            title = fromPhone,
                            text = textBody,
                            at = ts,
                            source = if (sandboxMode) MessageSource.SIMULATION else MessageSource.NOTIFICATION,
                            conversationId = convId,
                        ),
                    )
                    val msgSummary = when (res) {
                        is InboxResult.Duplicate -> "Duplicate customer message ignored"
                        is InboxResult.Stored -> "Customer ($contactName): processed -> ${res.agent}"
                        else -> res.toString()
                    }
                    events.updateAutomationEvent(eventRow, AutomationEventStatus.PROCESSED, msgSummary)
                    summaries += msgSummary
                    handled++
                }
            }
        }
        return if (handled == 0 && summaries.any { it.startsWith("Duplicate") }) {
            WebhookProcessResult.DuplicateIgnored(summaries.first())
        } else {
            WebhookProcessResult.Processed(handled, summaries)
        }
    }

    /** Sends an Order Confirmation + Order ID to customer and complete order ticket to Chef WhatsApp. */
    suspend fun dispatchOrderConfirmedToWhatsAppAndChef(order: Order, sandboxMode: Boolean = true): List<String> {
        val owner = settingsRepository.settings.first()
        val notes = mutableListOf<String>()

        val itemSummary = order.items.joinToString("\n") { "• ${it.name} × ${it.quantity} — ${formatRupees(it.lineTotalPaise)}" }
        val customerMsg = buildString {
            append("✅ Order Confirmed — ${owner.businessName}\n")
            append("Order ID: ${order.orderNumber}\n")
            append("Items:\n$itemSummary\n")
            append("Total: ${formatRupees(order.totalPaise)}\n")
            append("Delivery to: ${order.deliveryAddress}\n")
            append("We are sending this to our kitchen now.\n")
            append("${owner.businessName}, ${owner.businessAddress}")
            if (owner.googleMapsUrl.isNotBlank()) append("\nMap: ${owner.googleMapsUrl}")
        }
        when (val custSend = cloudClient.sendText(order.customerPhone, customerMsg, sandboxMode)) {
            is WhatsAppSendResult.Sent -> notes += "Customer WhatsApp confirmation sent (${custSend.messageId})"
            is WhatsAppSendResult.SandboxSimulated -> notes += "[Sandbox] Customer confirmation recorded (${custSend.sandboxId})"
            is WhatsAppSendResult.NotConfigured -> notes += "Customer confirmation not sent automatically (missing ${custSend.missing})"
            is WhatsAppSendResult.Failed -> {
                notes += "Customer WhatsApp send failed: ${custSend.error}"
                order.conversationId?.let { cid ->
                    takeover.triggerTakeover(
                        conversationId = cid,
                        reason = TakeoverReason.WHATSAPP_API_FAILURE,
                        reasonDetail = custSend.error,
                        lastCustomerMessage = "",
                        lastCompletedStep = "Order ${order.orderNumber} created",
                        requiredAction = "Send confirmation ${order.orderNumber} to ${order.customerPhone} on WhatsApp manually",
                        orderId = order.id,
                        incidentKey = "cust-wa:${order.id}",
                        isSystemError = true,
                    )
                }
            }
        }

        val chefPhone = PhoneValidator.normalizeIndianMobile(owner.operatorNumber)
        if (chefPhone != null) {
            val chefTicket = buildString {
                append("🍳 NEW ORDER — ${order.orderNumber}\n")
                append("Customer: ${order.customerName} (${order.customerPhone})\n")
                append("Items:\n$itemSummary\n")
                if (order.notes.isNotBlank()) append("Notes: ${order.notes}\n")
                append("Reply with: ACCEPT ${order.orderNumber}, PREPARING ${order.orderNumber}, or READY ${order.orderNumber}")
            }
            when (val chefSend = cloudClient.sendText(chefPhone, chefTicket, sandboxMode)) {
                is WhatsAppSendResult.Sent -> notes += "Chef ticket sent to $chefPhone (${chefSend.messageId})"
                is WhatsAppSendResult.SandboxSimulated -> notes += "[Sandbox] Chef ticket simulated to $chefPhone"
                is WhatsAppSendResult.NotConfigured -> notes += "Chef WhatsApp ticket queued (missing ${chefSend.missing})"
                is WhatsAppSendResult.Failed -> notes += "Chef WhatsApp send failed: ${chefSend.error}"
            }
        }
        return notes
    }

    suspend fun handleChefWebhookCommand(text: String, sandboxMode: Boolean = true): String = chefCommands.handle(text)

    private fun extractMessageText(m: kotlinx.serialization.json.JsonObject): String {
        m["text"]?.jsonObject?.get("body")?.jsonPrimitive?.contentOrNull?.let { return it }
        m["interactive"]?.jsonObject?.let { inter ->
            inter["button_reply"]?.jsonObject?.let { br ->
                return br["id"]?.jsonPrimitive?.contentOrNull ?: br["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            inter["list_reply"]?.jsonObject?.let { lr ->
                return lr["id"]?.jsonPrimitive?.contentOrNull ?: lr["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }
        m["button"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull?.let { return it }
        return ""
    }
}
