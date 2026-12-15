package com.sapnaskitchen.aiagent.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.notifications.WorkflowWatchdogRunner
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.automation.whatsapp.WhatsAppWebhookProcessor
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The customer test number used by every sandbox action. */
const val SANDBOX_TEST_PHONE = "+919876543210"

@HiltViewModel
class WorkflowSimulatorViewModel @Inject constructor(
    private val webhookProcessor: WhatsAppWebhookProcessor,
    private val paymentWorkflow: PaymentWorkflowUseCases,
    private val watchdog: WorkflowWatchdogRunner,
    private val orders: OrderRepository,
    private val conversations: ConversationRepository,
    private val settingsRepository: SettingsRepository,
    private val notifications: OwnerNotificationEngine,
    private val takeover: TakeoverCoordinator,
    private val clock: Clock,
) : ViewModel() {

    suspend fun simulateCustomerWebhook(phone: String, message: String): String {
        val cleanPhone = phone.filter(Char::isDigit).takeLast(10)
        val wamid = "wamid.sandbox.${clock.now()}"
        val payload = """
            {
              "object": "whatsapp_business_account",
              "entry": [{
                "changes": [{
                  "value": {
                    "contacts": [{"wa_id": "91$cleanPhone", "profile": {"name": "WhatsApp Customer"}}],
                    "messages": [{
                      "from": "91$cleanPhone",
                      "id": "$wamid",
                      "timestamp": "${clock.now() / 1000L}",
                      "type": "text",
                      "text": {"body": "${message.replace("\"", "'")}"}
                    }]
                  }
                }]
              }]
            }
        """.trimIndent()
        return when (val r = webhookProcessor.processWebhookPayload(payload, sandboxMode = true)) {
            is WhatsAppWebhookProcessor.WebhookProcessResult.Processed -> r.summaries.joinToString("\n")
            is WhatsAppWebhookProcessor.WebhookProcessResult.DuplicateIgnored -> "Duplicate webhook blocked: ${r.eventId}"
            is WhatsAppWebhookProcessor.WebhookProcessResult.Failed -> "Failed: ${r.reason}"
        }
    }

    suspend fun simulateChefWebhook(command: String): String {
        val chefPhone = settingsRepository.settings.first().operatorNumber.filter(Char::isDigit).takeLast(10)
        val wamid = "wamid.chef.${clock.now()}"
        val payload = """
            {
              "object": "whatsapp_business_account",
              "entry": [{
                "changes": [{
                  "value": {
                    "contacts": [{"wa_id": "91$chefPhone", "profile": {"name": "Kitchen Chef"}}],
                    "messages": [{
                      "from": "91$chefPhone",
                      "id": "$wamid",
                      "timestamp": "${clock.now() / 1000L}",
                      "type": "text",
                      "text": {"body": "${command.replace("\"", "'")}"}
                    }]
                  }
                }]
              }]
            }
        """.trimIndent()
        return when (val r = webhookProcessor.processWebhookPayload(payload, sandboxMode = true)) {
            is WhatsAppWebhookProcessor.WebhookProcessResult.Processed -> r.summaries.joinToString("\n")
            is WhatsAppWebhookProcessor.WebhookProcessResult.DuplicateIgnored -> "Duplicate: ${r.eventId}"
            is WhatsAppWebhookProcessor.WebhookProcessResult.Failed -> "Failed: ${r.reason}"
        }
    }

    suspend fun simulatePaymentWebhook(captured: Boolean): String {
        // Only ever touch the sandbox test customer's newest unpaid order, never a real customer's order.
        val latest = orders.observeOrders().first()
            .filter {
                it.customerPhone == SANDBOX_TEST_PHONE && it.status != OrderStatus.CANCELLED &&
                    it.paymentStatus != com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED
            }
            .maxByOrNull { it.createdAt }
            ?: return "No unpaid order for the sandbox test customer ${SANDBOX_TEST_PHONE} found."
        val txId = "SIM_PAY_${clock.now() % 100_000}"
        val status = if (captured) "CAPTURED" else "FAILED"
        val json = """
            {"event":"payment.${status.lowercase()}","order_number":"${latest.orderNumber}","transaction_id":"$txId","amount_paise":${latest.totalPaise},"status":"$status","failure_reason":"Simulated gateway decline"}
        """.trimIndent()
        val r = paymentWorkflow.processGatewayWebhookJson(
            json,
            method = com.sapnaskitchen.aiagent.domain.model.PaymentMethod.SANDBOX_SIMULATED,
            verifiedBy = "SANDBOX_TEST",
        )
        return when (r) {
            com.sapnaskitchen.aiagent.core.result.ActionResult.Success ->
                "[Sandbox] Test payment recorded for ${latest.orderNumber} ($txId). No real money moved."
            is com.sapnaskitchen.aiagent.core.result.ActionResult.Blocked ->
                "Payment gateway result for ${latest.orderNumber}: ${r.message}"
        }
    }

    suspend fun simulateTakeoverTrigger(reason: TakeoverReason, detail: String): String {
        val convId = conversations.findOrCreate("+919876543210", "Sandbox Test Customer")
        val id = takeover.triggerTakeover(
            conversationId = convId,
            reason = reason,
            reasonDetail = detail,
            lastCustomerMessage = "Simulated trigger: ${reason.label}",
            lastCompletedStep = "Sandbox verification",
            requiredAction = "Open Human Intervention Center and take control",
            incidentKey = "sandbox:${reason.name}:${clock.now() / 1000L}",
            isSystemError = reason == TakeoverReason.WHATSAPP_API_FAILURE || reason == TakeoverReason.AI_SERVICE_FAILURE || reason == TakeoverReason.WORKFLOW_TIMEOUT,
        )
        return "Triggered ${reason.label} (incident=$id) — AI paused & high-priority alert sent."
    }

    suspend fun simulateChefDelayTimeout(): String {
        val latest = orders.observeOrders().first().firstOrNull { it.status.isActive }
            ?: return "Create or select an active order first."
        notifications.emitOrderNotification(
            type = OwnerNotificationType.ORDER_PENDING_DELAYED,
            order = latest,
            detail = "Order pending in ${latest.status.label} beyond configured timeout",
            eventKey = "sim-delay:${latest.id}:${clock.now()}",
        )
        latest.conversationId?.let { cid ->
            takeover.triggerTakeover(
                conversationId = cid,
                reason = TakeoverReason.CHEF_RESPONSE_TIMEOUT,
                reasonDetail = "Chef did not respond within timeout window",
                lastCustomerMessage = "",
                lastCompletedStep = "${latest.orderNumber} (${latest.status.label})",
                requiredAction = "Call chef (+917490070723) and update order status",
                orderId = latest.id,
                incidentKey = "sim-chef-timeout:${latest.id}:${clock.now()}",
            )
        }
        val summary = watchdog.runOnce()
        return "Simulated chef delay notification for ${latest.orderNumber} (watchdog scanned: ${summary.delayedOrdersFlagged} delayed)."
    }
}

@Composable
fun WorkflowSimulatorScreen(
    onBack: () -> Unit,
    onOpenTakeoverCenter: () -> Unit,
    onOpenNotifications: () -> Unit,
    vm: WorkflowSimulatorViewModel = hiltViewModel(),
) {
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf("9876543210") }
    var custText by remember { mutableStateOf("I want to speak to a human please") }
    var chefCmd by remember { mutableStateOf("9876543210") }
    var output by remember { mutableStateOf("Ready. Nothing sends real WhatsApp/Porter/Payment requests.") }

    SkScreen(title = "WhatsApp & Workflow Sandbox", subtitle = "Safe Meta Webhook, Chef, Payment & Takeover test runner", onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            item {
                InfoBanner(
                    "SANDBOX MODE ONLY: Simulates Meta WhatsApp Cloud API webhooks, Chef WhatsApp commands, Payment Gateway verification, and AI Takeover alerts safely on-device.",
                    StatusTone.Info,
                )
            }
            item {
                SkCard {
                    Text("Last Execution Output", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(output, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            item { SectionHeader("1. Customer WhatsApp Webhook") }
            item {
                SkCard {
                    OutlinedTextField(phone, { phone = it }, label = { Text("Customer phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Spacing.xs))
                    OutlinedTextField(custText, { custText = it }, label = { Text("Customer WhatsApp message") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Spacing.sm))
                    PrimaryButton("Simulate Customer Webhook", onClick = { scope.launch { output = vm.simulateCustomerWebhook(phone, custText) } })
                }
            }
            item { SectionHeader("2. Chef WhatsApp commands (from the chef number in Business profile)") }
            item {
                SkCard {
                    OutlinedTextField(chefCmd, { chefCmd = it }, label = { Text("Order ID or customer number") }, singleLine = true,
                        supportingText = { Text("The chef's reply is the command plus this, e.g. READY 9876543210. Leave empty to test a bare reply.") },
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Spacing.sm))
                    fun send(cmd: String) { scope.launch { output = vm.simulateChefWebhook("$cmd ${chefCmd.trim()}".trim()) } }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SecondaryButton("ACCEPT", { send("ACCEPT") }, Modifier.weight(1f))
                        SecondaryButton("REJECT", { send("REJECT") }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SecondaryButton("PREPARING", { send("PREPARING") }, Modifier.weight(1f))
                        PrimaryButton("READY", { send("READY") }, Modifier.weight(1f))
                    }
                }
            }
            item { SectionHeader("3. Payment Webhook (Latest Active Order)") }
            item {
                SkCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        PrimaryButton("Simulate Paid TX", { scope.launch { output = vm.simulatePaymentWebhook(true) } }, Modifier.weight(1f))
                        SecondaryButton("Simulate Pay Fail", { scope.launch { output = vm.simulatePaymentWebhook(false) } }, Modifier.weight(1f))
                    }
                }
            }
            item { SectionHeader("4. Takeover & Notification Test Triggers") }
            item {
                SkCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SecondaryButton("AI API Error", { scope.launch { output = vm.simulateTakeoverTrigger(TakeoverReason.AI_SERVICE_FAILURE, "HTTP 503 Gemini timeout") } }, Modifier.weight(1f))
                        SecondaryButton("WhatsApp API Fail", { scope.launch { output = vm.simulateTakeoverTrigger(TakeoverReason.WHATSAPP_API_FAILURE, "Meta Cloud API rate limit") } }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        SecondaryButton("Chef Timeout", { scope.launch { output = vm.simulateChefDelayTimeout() } }, Modifier.weight(1f))
                        SecondaryButton("Porter Fail", { scope.launch { output = vm.simulateTakeoverTrigger(TakeoverReason.PORTER_BOOKING_FAILED, "No riders in zone") } }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        PrimaryButton("Notification Center", onClick = onOpenNotifications, modifier = Modifier.weight(1f))
                        SecondaryButton("Intervention Queue", onClick = onOpenTakeoverCenter, modifier = Modifier.weight(1f))
                    }
                }
            }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
    }
}
