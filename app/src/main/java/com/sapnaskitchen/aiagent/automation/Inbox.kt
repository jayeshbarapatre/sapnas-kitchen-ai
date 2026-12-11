package com.sapnaskitchen.aiagent.automation

import android.content.Context
import com.sapnaskitchen.aiagent.ai.AgentBrain
import com.sapnaskitchen.aiagent.ai.AgentEffect
import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.AgentStage
import com.sapnaskitchen.aiagent.ai.LanguageModel
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.Templates
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenEventType
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** One incoming WhatsApp message, from a captured notification or typed in by the owner. */
data class IncomingMessage(
    /** Notification title: the contact name or the number as WhatsApp shows it. */
    val title: String,
    val text: String,
    /** Message time reported by WhatsApp (or entry time). */
    val at: Long,
    val source: MessageSource,
    /** For manual entry the owner picks the chat directly. */
    val conversationId: Long? = null,
)

/** Local alerts to the owner (Android notifications). Abstracted for tests. */
interface OwnerNotifier {
    fun alert(title: String, text: String)
}

class AndroidOwnerNotifier @Inject constructor(@ApplicationContext private val context: Context) : OwnerNotifier {
    override fun alert(title: String, text: String) {
        Notifications.post(context, (title + text).hashCode(), Notifications.CHANNEL_ALERTS, title, text)
    }
}

/** "9876543210 READY", "READY +91 98765 43210", "SK-0012 ready". */
object KitchenCommandParser {
    sealed interface Command {
        data class ReadyByPhone(val phoneE164: String) : Command
        data class ReadyByOrderNumber(val orderNumber: String) : Command
    }

    private val phoneFirst = Regex("^\\s*(\\+?[\\d][\\d\\s-]{8,16})\\s+ready\\W*$", RegexOption.IGNORE_CASE)
    private val readyFirst = Regex("^\\s*ready\\s+(\\+?[\\d][\\d\\s-]{8,16})\\W*$", RegexOption.IGNORE_CASE)
    private val orderNo = Regex("^\\s*(?:ready\\s+)?#?([A-Za-z]{1,4}-?\\d{1,6})(?:\\s+ready)?\\W*$", RegexOption.IGNORE_CASE)

    fun parse(text: String): Command? {
        val t = text.trim()
        (phoneFirst.find(t) ?: readyFirst.find(t))?.let { m ->
            return PhoneValidator.normalizeIndianMobile(m.groupValues[1])?.let { Command.ReadyByPhone(it) }
        }
        if (Regex("\\bready\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) {
            orderNo.find(t)?.let { return Command.ReadyByOrderNumber(it.groupValues[1].uppercase()) }
        }
        return null
    }
}

object OperatorMatcher {
    /** True only when the owner configured an operator and the notification title matches it exactly. */
    fun isOperator(title: String, settings: OwnerSettings): Boolean {
        val name = settings.operatorDisplayName.trim()
        if (name.isNotEmpty() && title.trim().equals(name, ignoreCase = true)) return true
        val op = PhoneValidator.normalizeIndianMobile(settings.operatorNumber) ?: return false
        return PhoneValidator.normalizeIndianMobile(title) == op
    }
}

sealed interface InboxResult {
    data object CaptureDisabled : InboxResult
    data object Duplicate : InboxResult
    data class Ignored(val reason: String) : InboxResult
    data class CommandHandled(val status: AutomationEventStatus, val summary: String) : InboxResult
    data class Stored(val conversationId: Long, val agent: AgentOutcome) : InboxResult
}

sealed interface AgentOutcome {
    data class Skipped(val reason: String) : AgentOutcome
    data class Drafted(val messageId: Long) : AgentOutcome
    data class Failed(val reason: String) : AgentOutcome
}

fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * Entry point for every incoming message. Operator commands are handled (never stored as customer chats);
 * customer messages are stored once (deduplicated) and then offered to the AI agent if every gate allows it.
 */
@Singleton
class InboxProcessor @Inject constructor(
    private val settings: SettingsRepository,
    private val conversations: ConversationRepository,
    private val orders: OrderRepository,
    private val events: EventRepository,
    private val audit: AuditRepository,
    private val lifecycle: OrderLifecycle,
    private val agent: AgentRunner,
    private val notifier: OwnerNotifier,
) {
    private val mutex = Mutex()

    suspend fun process(m: IncomingMessage): InboxResult = mutex.withLock {
        val owner = settings.settings.first()
        if (m.source == MessageSource.NOTIFICATION && !owner.whatsAppCaptureEnabled) return InboxResult.CaptureDisabled
        val text = m.text.trim()
        if (text.isEmpty()) return InboxResult.Ignored("Empty message")
        val dedupe = sha256("${m.title}|${m.at}|$text")

        if (m.source == MessageSource.NOTIFICATION && OperatorMatcher.isOperator(m.title, owner)) {
            return handleOperator(text, dedupe, owner)
        }

        val convId = m.conversationId ?: resolveConversation(m.title)
        val stored = conversations.addMessage(
            convId, MessageDirection.INCOMING, MessageAuthor.CUSTOMER, m.source, text,
            externalKey = if (m.source == MessageSource.NOTIFICATION) dedupe else null, at = m.at,
        ) ?: return InboxResult.Duplicate
        return InboxResult.Stored(convId, agent.onCustomerMessage(convId, text, stored))
    }

    private suspend fun resolveConversation(title: String): Long {
        PhoneValidator.normalizeIndianMobile(title)?.let { phone ->
            return conversations.findOrCreate(phone, PhoneValidator.display(phone))
        }
        conversations.findByTitle(title).firstOrNull()?.let { return it.id }
        // A saved contact without a visible number: keep a placeholder until the owner links the real number.
        val id = conversations.findOrCreate("unknown:$title", title)
        conversations.setNotificationTitle(id, title)
        return id
    }

    private suspend fun handleOperator(text: String, dedupe: String, owner: OwnerSettings): InboxResult {
        val eventId = events.recordAutomationEvent("KITCHEN_COMMAND", dedupe, "Operator message received")
            ?: return InboxResult.Duplicate
        suspend fun finish(status: AutomationEventStatus, summary: String, orderId: Long? = null): InboxResult {
            events.updateAutomationEvent(eventId, status, summary, orderId)
            audit.log(AuditCategory.AUTOMATION, "Kitchen command: ${status.label}", summary)
            if (status != AutomationEventStatus.PROCESSED && status != AutomationEventStatus.IGNORED) notifier.alert("Kitchen command needs attention", summary)
            return InboxResult.CommandHandled(status, summary)
        }
        if (!owner.kitchenCommandsEnabled) return finish(AutomationEventStatus.IGNORED, "Kitchen commands are turned off; message not acted on.")
        val cmd = KitchenCommandParser.parse(text) ?: return finish(AutomationEventStatus.IGNORED, "Not a recognised command.")
        val candidates = when (cmd) {
            is KitchenCommandParser.Command.ReadyByPhone -> orders.ordersForPhoneWithStatus(cmd.phoneE164, OrderStatus.readyEligible)
            is KitchenCommandParser.Command.ReadyByOrderNumber -> orders.ordersWithStatus(OrderStatus.readyEligible)
                .filter { it.orderNumber.replace("-", "").equals(cmd.orderNumber.replace("-", ""), ignoreCase = true) }
        }
        val label = when (cmd) {
            is KitchenCommandParser.Command.ReadyByPhone -> "phone ending ${cmd.phoneE164.takeLast(4)}"
            is KitchenCommandParser.Command.ReadyByOrderNumber -> cmd.orderNumber
        }
        return when (candidates.size) {
            0 -> finish(AutomationEventStatus.REJECTED, "READY for $label: no confirmed order in the kitchen matches. Nothing changed.")
            1 -> {
                val order = candidates.single()
                // Walk only whitelisted steps (CONFIRMED → SENT_TO_KITCHEN → READY); every step is audited by the lifecycle.
                var r: ActionResult = ActionResult.Success
                if (order.status == OrderStatus.CONFIRMED) r = lifecycle.transition(order.id, OrderStatus.SENT_TO_KITCHEN, actor = "OPERATOR", note = "READY command")
                if (r == ActionResult.Success) r = lifecycle.transition(order.id, OrderStatus.READY, actor = "OPERATOR", note = "READY command")
                when (r) {
                    ActionResult.Success -> {
                        events.logKitchenEvent(KitchenEventType.READY_COMMAND, "OPERATOR", "READY for $label", order.id)
                        // Delivery booking is never started automatically; the owner continues from the order screen.
                        finish(AutomationEventStatus.PROCESSED, "${order.orderNumber} marked READY by operator command.", order.id)
                    }
                    is ActionResult.Blocked -> finish(AutomationEventStatus.REJECTED, "READY for ${order.orderNumber} blocked: ${r.message}", order.id)
                }
            }
            else -> finish(AutomationEventStatus.NEEDS_REVIEW,
                "READY for $label matches ${candidates.size} orders (${candidates.joinToString { it.orderNumber }}). Mark the right one manually.")
        }
    }
}

/**
 * Runs the AI agent for one customer message, only when every gate allows it. The reply is stored as a DRAFT;
 * the app never claims it was delivered. Sending happens through WhatsApp by the owner (handoff).
 */
@Singleton
class AgentRunner @Inject constructor(
    private val settings: SettingsRepository,
    private val conversations: ConversationRepository,
    private val menu: MenuRepository,
    private val model: LanguageModel,
    private val createOrder: CreateManualOrderUseCase,
    private val setPriority: SetPriorityRequestUseCase,
    private val audit: AuditRepository,
    private val notifier: OwnerNotifier,
    private val clock: Clock,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun loadSession(raw: String): AgentSession =
        if (raw.isBlank()) AgentSession() else runCatching { json.decodeFromString(AgentSession.serializer(), raw) }.getOrDefault(AgentSession())

    suspend fun onCustomerMessage(conversationId: Long, text: String, messageId: Long): AgentOutcome {
        val owner = settings.settings.first()
        val conv = conversations.getConversation(conversationId) ?: return AgentOutcome.Skipped("Chat not found")
        val now = clock.now()
        val gate = when {
            owner.aiStatus != AiStatus.ACTIVE -> "AI is paused"
            !conv.aiEnabled -> "AI is off for this chat"
            conv.manualTakeover -> "Owner has taken over this chat"
            conv.lockHeldBy(now) == SendLockHolder.OWNER -> "Owner is replying"
            conv.lockHeldBy(now) == SendLockHolder.AI -> "AI is already working on this chat"
            else -> null
        }
        if (gate != null) return AgentOutcome.Skipped(gate)

        conversations.setSendLock(conversationId, SendLockHolder.AI, now + LOCK_MS)
        try {
            val items = menu.observeMenu().first()
            val session = loadSession(conv.agentState)
            val u = when (val r = model.understand(text, items, session)) {
                is ModelResult.Failed -> {
                    audit.log(AuditCategory.AI, "AI could not read a message", r.message)
                    notifier.alert("AI could not reply", "${conv.customerName}: ${r.message}. Please reply yourself.")
                    return AgentOutcome.Failed(r.message)
                }
                is ModelResult.Understood -> r.understanding
            }
            val decision = AgentBrain.decide(session, u, items, owner)
            var next = decision.session
            var reply = decision.reply
            for (e in decision.effects) when (e) {
                is AgentEffect.SubmitOrder -> {
                    val outcome = submit(conv.id, conv.customerPhone, e.session, owner)
                    next = next.copy(orderId = outcome.first ?: next.orderId, stage = if (outcome.first == null) AgentStage.ESCALATED else next.stage)
                    reply = outcome.second
                }
                is AgentEffect.RecordPriorityRequest -> next.orderId?.let { setPriority(it, true, e.note) }
                is AgentEffect.Escalate -> {
                    conversations.setTakeover(conv.id, true)
                    audit.log(AuditCategory.AI, "Chat handed to owner", "${conv.customerName}: ${e.reason}")
                    notifier.alert("Customer needs you", "${conv.customerName}: ${e.reason}")
                }
            }
            conversations.setAgentState(conv.id, json.encodeToString(AgentSession.serializer(), next))
            val draftId = conversations.addMessage(conv.id, MessageDirection.OUTGOING, MessageAuthor.AI, MessageSource.APP, reply,
                outgoingState = OutgoingState.DRAFT) ?: return AgentOutcome.Failed("Draft not stored")
            audit.log(AuditCategory.AI, "AI drafted a reply", "Chat ${conv.id}, intent ${u.intent}")
            return AgentOutcome.Drafted(draftId)
        } finally {
            conversations.setSendLock(conversationId, SendLockHolder.NONE, 0)
        }
    }

    /** Creates the order through the normal use case. Returns (orderId or null, reply text). */
    private suspend fun submit(conversationId: Long, phone: String, s: AgentSession, owner: OwnerSettings): Pair<Long?, String> {
        val t = Templates(s.language)
        val validPhone = PhoneValidator.normalizeIndianMobile(phone)
        if (validPhone == null) {
            conversations.setTakeover(conversationId, true)
            notifier.alert("Order needs your help", "Customer's phone number is not known. Link the number and create the order manually.")
            return null to t.handover()
        }
        val menuById = menu.observeMenu().first().associateBy { it.id }
        val lines = s.items.mapNotNull { (id, q) -> menuById[id]?.let { OrderItem(menuItemId = id, name = it.name, unitPricePaise = it.pricePaise, quantity = q) } }
        val request = NewOrderRequest(
            customerName = s.customerName.orEmpty(), customerPhone = validPhone, deliveryAddress = s.address.orEmpty(),
            items = lines, deliveryFeePaise = 0, notes = "Taken by AI on WhatsApp",
            customerConfirmed = true, priorityRequested = s.priorityNote != null, priorityNote = s.priorityNote.orEmpty(),
            source = OrderSource.WHATSAPP, conversationId = conversationId, requestKey = "chat-$conversationId-turn-${s.turns}",
        )
        return when (val r = createOrder(request, actor = "AI")) {
            is CreateManualOrderUseCase.Result.Created ->
                r.orderId to AgentBrain.afterSubmit(s.language, r.status == OrderStatus.CONFIRMED, owner.defaultDeliveryEstimateMinutes)
            is CreateManualOrderUseCase.Result.Duplicate -> r.existingOrderId to t.orderWithTeam()
            is CreateManualOrderUseCase.Result.Invalid -> {
                conversations.setTakeover(conversationId, true)
                notifier.alert("Order needs your help", r.errors.joinToString("; "))
                null to t.handover()
            }
        }
    }

    companion object {
        const val LOCK_MS = 60_000L
    }
}

/** Owner actions on a chat. Nothing here sends a message: replies are handed to WhatsApp for the owner to send. */
class ChatActions @Inject constructor(
    private val conversations: ConversationRepository,
    private val audit: AuditRepository,
    private val inbox: InboxProcessor,
    private val clock: Clock,
) {
    /** Owner starts writing: AI is held off for [OWNER_LOCK_MS]. */
    suspend fun ownerTyping(conversationId: Long) =
        conversations.setSendLock(conversationId, SendLockHolder.OWNER, clock.now() + OWNER_LOCK_MS)

    /** Stores the owner's reply and takes the chat over from the AI. Returns the message id to hand to WhatsApp. */
    suspend fun ownerReply(conversationId: Long, text: String): Long? {
        if (text.isBlank()) return null
        conversations.setSendLock(conversationId, SendLockHolder.OWNER, clock.now() + OWNER_LOCK_MS)
        val conv = conversations.getConversation(conversationId)
        if (conv != null && !conv.manualTakeover) takeOver(conversationId)
        return conversations.addMessage(conversationId, MessageDirection.OUTGOING, MessageAuthor.OWNER, MessageSource.APP, text,
            outgoingState = OutgoingState.DRAFT)
    }

    /** The draft was opened in WhatsApp. The owner still has to press send there; delivery is not confirmed. */
    suspend fun markHandedOff(messageId: Long) {
        conversations.setOutgoingState(messageId, OutgoingState.HANDED_TO_WHATSAPP)
        audit.log(AuditCategory.CONVERSATION, "Reply opened in WhatsApp", "Message $messageId (sending not confirmed)")
    }

    suspend fun discard(messageId: Long) {
        conversations.setOutgoingState(messageId, OutgoingState.DISCARDED)
        audit.log(AuditCategory.CONVERSATION, "Draft discarded", "Message $messageId")
    }

    suspend fun takeOver(conversationId: Long) {
        conversations.setTakeover(conversationId, true)
        audit.log(AuditCategory.CONVERSATION, "Owner took over chat", "Chat $conversationId")
    }

    /** Explicit owner decision. Clears the lock; an escalated AI session starts fresh. */
    suspend fun resumeAi(conversationId: Long) {
        conversations.setTakeover(conversationId, false)
        conversations.setSendLock(conversationId, SendLockHolder.NONE, 0)
        val conv = conversations.getConversation(conversationId)
        if (conv != null && conv.agentState.contains("\"ESCALATED\"")) conversations.setAgentState(conversationId, "")
        audit.log(AuditCategory.CONVERSATION, "Owner resumed AI for chat", "Chat $conversationId")
    }

    /** Owner copies in a message the customer sent (when notification capture is off or missed it). */
    suspend fun addCustomerMessage(conversationId: Long, text: String): InboxResult =
        inbox.process(IncomingMessage("", text, clock.now(), MessageSource.MANUAL, conversationId))

    companion object {
        const val OWNER_LOCK_MS = 10 * 60_000L
    }
}
