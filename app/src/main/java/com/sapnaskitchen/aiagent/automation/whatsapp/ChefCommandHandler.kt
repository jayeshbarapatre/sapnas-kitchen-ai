package com.sapnaskitchen.aiagent.automation.whatsapp

import com.sapnaskitchen.aiagent.automation.AutoBookOutcome
import com.sapnaskitchen.aiagent.automation.AutoPorterBooker
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.KitchenEventType
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chef replies (ACCEPT / PREPARING / READY / REJECT, optionally followed by an order ID or the customer's number).
 * Shared by the WhatsApp Cloud webhook (and its sandbox) and by captured WhatsApp notifications on the phone, so
 * the chef has the same commands on every path. Order matching never guesses between customers.
 */
@Singleton
class ChefCommandHandler @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val orders: OrderRepository,
    private val lifecycle: OrderLifecycle,
    private val events: EventRepository,
    private val audit: AuditRepository,
    private val notifications: OwnerNotificationEngine,
    private val takeover: TakeoverCoordinator,
    private val autoPorterBooker: AutoPorterBooker,
    private val paymentWorkflow: PaymentWorkflowUseCases,
    private val clock: Clock,
) {
    sealed interface ChefAction {
        val orderRef: String?
        data class Accept(override val orderRef: String? = null) : ChefAction
        data class Preparing(override val orderRef: String? = null) : ChefAction
        data class Ready(override val orderRef: String? = null) : ChefAction
        data class Reject(override val orderRef: String? = null) : ChefAction
    }

    object ChefActionParser {
        private val acceptRe = Regex("^\\s*(?:chef_)?accept(?:\\s+#?([A-Za-z0-9-]+))?\\s*$", RegexOption.IGNORE_CASE)
        private val prepRe = Regex("^\\s*(?:chef_)?preparing(?:\\s+#?([A-Za-z0-9-]+))?\\s*$", RegexOption.IGNORE_CASE)
        private val readyRe = Regex("^\\s*(?:chef_)?(?:order\\s+)?(?:ready|done)(?:\\s+#?([A-Za-z0-9-]+))?\\s*$", RegexOption.IGNORE_CASE)
        private val rejectRe = Regex("^\\s*(?:chef_)?reject(?:\\s+#?([A-Za-z0-9-]+))?\\s*$", RegexOption.IGNORE_CASE)

        fun parse(text: String): ChefAction? {
            val clean = text.trim()
            acceptRe.find(clean)?.let { return ChefAction.Accept(it.groupValues[1].ifBlank { null }) }
            prepRe.find(clean)?.let { return ChefAction.Preparing(it.groupValues[1].ifBlank { null }) }
            readyRe.find(clean)?.let { return ChefAction.Ready(it.groupValues[1].ifBlank { null }) }
            rejectRe.find(clean)?.let { return ChefAction.Reject(it.groupValues[1].ifBlank { null }) }
            return null
        }
    }

    suspend fun handle(text: String): String {
        val action = ChefActionParser.parse(text)
            ?: return "Unrecognized chef message '$text'. Expected ACCEPT / PREPARING / READY / REJECT."
        val targetOrder = when (val match = resolveOrderForChefAction(action)) {
            is ChefOrderMatch.Found -> match.order
            is ChefOrderMatch.NotFound -> {
                audit.log(AuditCategory.AUTOMATION, "Chef command not applied", "${text.trim()}: ${match.reason}")
                notifications.emit(
                    eventKey = "chef-unmatched:${text.trim().lowercase()}:${clock.now() / 60_000L}",
                    type = OwnerNotificationType.AI_TAKEOVER_ALERT,
                    title = "Chef reply needs you",
                    body = "Chef sent \"${text.trim()}\" but it was not applied: ${match.reason}",
                    customerPhone = null,
                    statusLabel = "Chef command not matched",
                )
                return "Chef command '${text.trim()}' not applied: ${match.reason}"
            }
        }

        return when (action) {
            is ChefAction.Accept -> {
                var r: ActionResult = ActionResult.Success
                if (targetOrder.status == OrderStatus.PENDING_OWNER_CONFIRMATION && targetOrder.customerConfirmedAt != null) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.CONFIRMED, actor = "CHEF", note = "Chef accepted on WhatsApp")
                }
                if (r == ActionResult.Success && targetOrder.status == OrderStatus.CONFIRMED) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.SENT_TO_KITCHEN, actor = "CHEF", note = "Chef accepted ticket")
                } else if (r == ActionResult.Success && targetOrder.status == OrderStatus.PENDING_OWNER_CONFIRMATION) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.SENT_TO_KITCHEN, actor = "CHEF", note = "Chef accepted ticket")
                }
                if (r is ActionResult.Blocked) "Chef ACCEPT blocked: ${r.message}" else {
                    events.logKitchenEvent(KitchenEventType.NOTE, "CHEF_WHATSAPP", "Chef accepted ${targetOrder.orderNumber}", targetOrder.id)
                    "${targetOrder.orderNumber} accepted by chef."
                }
            }
            is ChefAction.Preparing -> {
                var r: ActionResult = ActionResult.Success
                if (targetOrder.status == OrderStatus.CONFIRMED) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.SENT_TO_KITCHEN, actor = "CHEF", note = "Chef started")
                }
                if (r == ActionResult.Success && targetOrder.status != OrderStatus.PREPARING) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.PREPARING, actor = "CHEF", note = "Chef started preparation")
                }
                if (r is ActionResult.Blocked) "Chef PREPARING blocked: ${r.message}" else "${targetOrder.orderNumber} marked Preparing."
            }
            is ChefAction.Ready -> {
                var r: ActionResult = ActionResult.Success
                if (targetOrder.status == OrderStatus.CONFIRMED) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.SENT_TO_KITCHEN, actor = "CHEF", note = "Chef READY")
                }
                if (r == ActionResult.Success) {
                    r = lifecycle.transition(targetOrder.id, OrderStatus.READY, actor = "CHEF", note = "Chef marked READY via WhatsApp")
                }
                if (r is ActionResult.Blocked) return "Chef READY blocked: ${r.message}"
                events.logKitchenEvent(KitchenEventType.READY_COMMAND, "CHEF_WHATSAPP", "READY for ${targetOrder.orderNumber}", targetOrder.id)
                val owner = settingsRepository.settings.first()
                var porterMsg = ""
                if (owner.porterAutomationEnabled) {
                    porterMsg = when (val auto = autoPorterBooker.bookOnReady(targetOrder.id)) {
                        is AutoBookOutcome.Booked -> {
                            paymentWorkflow.generatePaymentQrForOrder(targetOrder.id, actor = "AUTO_AFTER_PORTER")
                            " Auto-Porter booked (${auto.reference}); payment QR generated."
                        }
                        is AutoBookOutcome.Failed -> {
                            targetOrder.conversationId?.let { cid ->
                                takeover.triggerTakeover(
                                    conversationId = cid,
                                    reason = TakeoverReason.PORTER_BOOKING_FAILED,
                                    reasonDetail = auto.reason,
                                    lastCustomerMessage = "",
                                    lastCompletedStep = "${targetOrder.orderNumber} marked READY by chef",
                                    requiredAction = "Book Porter manually for ${targetOrder.orderNumber}",
                                    orderId = targetOrder.id,
                                    incidentKey = "porter-fail:${targetOrder.id}",
                                )
                            }
                            " Porter failed (${auto.reason})."
                        }
                        is AutoBookOutcome.NeedsManual -> " Delivery ready (${auto.reason})."
                        is AutoBookOutcome.Skipped -> ""
                    }
                }
                "${targetOrder.orderNumber} marked READY.$porterMsg"
            }
            is ChefAction.Reject -> {
                val r = lifecycle.transition(targetOrder.id, OrderStatus.CANCELLED, actor = "CHEF", note = "Rejected by chef via WhatsApp")
                if (r is ActionResult.Blocked) "Chef REJECT blocked: ${r.message}" else "${targetOrder.orderNumber} rejected & cancelled."
            }
        }
    }

    private sealed interface ChefOrderMatch {
        data class Found(val order: Order) : ChefOrderMatch
        data class NotFound(val reason: String) : ChefOrderMatch
    }

    /**
     * Finds the one order a chef command refers to. Never guesses: a named order that is not in a suitable state, or
     * more than one candidate, is refused so a customer's order can never be updated by a reply meant for another.
     */
    private suspend fun resolveOrderForChefAction(action: ChefAction): ChefOrderMatch {
        val eligible = when (action) {
            is ChefAction.Accept -> setOf(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderStatus.CONFIRMED)
            is ChefAction.Preparing -> setOf(OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN)
            is ChefAction.Ready -> OrderStatus.readyEligible
            is ChefAction.Reject -> setOf(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN, OrderStatus.PREPARING)
        }
        val ref = action.orderRef?.trim()
        if (!ref.isNullOrBlank()) {
            orders.findByOrderNumber(ref)?.let { o ->
                return if (o.status in eligible) ChefOrderMatch.Found(o)
                else ChefOrderMatch.NotFound("${o.orderNumber} is ${o.status.label}")
            }
            val phone = PhoneValidator.normalizeIndianMobile(ref)
                ?: return ChefOrderMatch.NotFound("no order or phone number \"$ref\"")
            val matches = orders.ordersForPhoneWithStatus(phone, eligible)
            return when (matches.size) {
                1 -> ChefOrderMatch.Found(matches.single())
                0 -> ChefOrderMatch.NotFound("no suitable active order for $phone")
                else -> ChefOrderMatch.NotFound(
                    "$phone has ${matches.size} active orders (${matches.joinToString { it.orderNumber }}); reply with the order ID",
                )
            }
        }
        val list = orders.ordersWithStatus(eligible)
        return when (list.size) {
            1 -> ChefOrderMatch.Found(list.single())
            0 -> ChefOrderMatch.NotFound("no suitable active order")
            else -> ChefOrderMatch.NotFound(
                "${list.size} orders could match (${list.joinToString { it.orderNumber }}); reply with the order ID",
            )
        }
    }

}
