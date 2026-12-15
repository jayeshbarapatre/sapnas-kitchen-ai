package com.sapnaskitchen.aiagent.automation.messaging

import com.sapnaskitchen.aiagent.automation.OwnerNotifier
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/** Formats a confirmed kitchen order ticket for the chef's WhatsApp. */
object ChefOrderTicket {
    fun format(order: Order, owner: OwnerSettings): String = buildString {
        appendLine("*CONFIRMED ORDER #${order.orderNumber}*")
        appendLine("Customer: ${order.customerName} (${PhoneValidator.display(order.customerPhone)})")
        appendLine("Ordered: ${TICKET_TIME.format(java.time.Instant.ofEpochMilli(order.createdAt).atZone(java.time.ZoneId.of("Asia/Kolkata")))}")
        appendLine("Items:")
        order.items.forEach { item ->
            appendLine("• ${item.quantity}× ${item.name}")
        }
        if (order.deliveryAddress.isNotBlank()) {
            appendLine("Drop: ${order.deliveryAddress}")
        }
        if (order.notes.isNotBlank()) {
            appendLine("Notes: ${order.notes}")
        }
        if (order.priorityRequested) {
            appendLine("PRIORITY: ${order.priorityNote.ifBlank { "Earlier delivery requested" }}")
        }
        appendLine("Total: ${formatRupees(order.totalPaise)}")
        appendLine()
        val biz = PhoneValidator.display(owner.businessWhatsAppNumber)
        append("Reply on $biz with one of:\nACCEPT ${order.orderNumber}\nREJECT ${order.orderNumber}\nPREPARING ${order.orderNumber}\nREADY ${order.orderNumber}")
    }

    private val TICKET_TIME: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", java.util.Locale.ENGLISH)
}

/**
 * Dispatches newly confirmed orders to the chef's WhatsApp number ([OwnerSettings.operatorNumber]).
 * Uses Meta Cloud API when configured, and always alerts the owner with a 1-tap WhatsApp handoff.
 */
@Singleton
class ChefDispatcher @Inject constructor(
    private val settings: SettingsRepository,
    private val credentials: CredentialRepository,
    private val events: EventRepository,
    private val audit: AuditRepository,
    private val notifier: OwnerNotifier,
    private val http: HttpExecutor,
    private val endpoints: IntegrationEndpoints,
) {
    suspend fun onOrderConfirmed(order: Order) {
        if (order.confirmedAt == null || order.status == OrderStatus.CANCELLED) return
        val owner = settings.settings.first()
        val chefPhone = PhoneValidator.normalizeIndianMobile(owner.operatorNumber) ?: return
        val key = "chef:${order.id}"
        if (events.recordAutomationEvent("CHEF_DISPATCH", key, "Confirmed ${order.orderNumber} → Chef ${PhoneValidator.display(chefPhone)}") == null) {
            return
        }
        val ticket = ChefOrderTicket.format(order, owner)
        val sentViaApi = trySendCloudApi(chefPhone, ticket)
        if (sentViaApi) {
            audit.log(AuditCategory.AUTOMATION, "Sent ${order.orderNumber} to chef", PhoneValidator.display(chefPhone))
            notifier.alert("Sent #${order.orderNumber} to Chef", "Chef (${PhoneValidator.display(chefPhone)}) notified via WhatsApp API.")
        } else {
            audit.log(AuditCategory.AUTOMATION, "Chef ticket ready for ${order.orderNumber}", PhoneValidator.display(chefPhone))
            notifier.alert(
                "Order #${order.orderNumber} confirmed — send to Chef",
                "Open Orders or Kitchen and tap \"Send to Chef\" to send to ${PhoneValidator.display(chefPhone)}.",
            )
        }
    }

    private suspend fun trySendCloudApi(toE164: String, text: String): Boolean {
        val token = credentials.get(CredentialKey.WHATSAPP_ACCESS_TOKEN) ?: return false
        val cfg = settings.integrationConfig.first()
        if (cfg.whatsAppPhoneNumberId.isBlank()) return false
        val body = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("to", toE164.filter(Char::isDigit))
            put("type", "text")
            putJsonObject("text") { put("body", text) }
        }.toString()
        val url = "${endpoints.metaGraph.trimEnd('/')}/${cfg.whatsAppGraphApiVersion}/${cfg.whatsAppPhoneNumberId.trim()}/messages"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            val res = http.execute(req)
            if (!res.isSuccessful) {
                audit.log(AuditCategory.AUTOMATION, "WhatsApp Cloud API chef send failed", httpFailure("WhatsApp", res).message)
                false
            } else true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
