package com.sapnaskitchen.aiagent.domain.model

@kotlinx.serialization.Serializable
data class MenuVariant(
    val name: String,
    val pricePaise: Long,
)

@kotlinx.serialization.Serializable
data class MenuAddon(
    val name: String,
    val pricePaise: Long,
)

data class MenuItem(
    val id: Long = 0,
    val name: String,
    val description: String,
    val category: String,
    val pricePaise: Long,
    val isVeg: Boolean,
    val isAvailable: Boolean,
    val prepTimeMinutes: Int,
    /** Archived items are hidden from the menu and cannot be ordered; past orders keep their price snapshots. */
    val isArchived: Boolean = false,
    val photoUri: String = "",
    val variants: List<MenuVariant> = emptyList(),
    val addons: List<MenuAddon> = emptyList(),
    val availableUntil: Long? = null,
) {
    val isOrderable: Boolean
        get() = isAvailable && !isArchived && (availableUntil == null || availableUntil > System.currentTimeMillis())
}

data class Customer(
    val id: Long,
    val name: String,
    val phone: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val addresses: List<CustomerAddress> = emptyList(),
    val orderCount: Int = 0,
) {
    val defaultAddress: CustomerAddress? get() = addresses.firstOrNull { it.isDefault } ?: addresses.firstOrNull()
}

/** A drop address belonging to exactly one customer. */
data class CustomerAddress(
    val id: Long = 0,
    val customerId: Long,
    val label: String,
    val address: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isDefault: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    val hasCoordinates: Boolean get() = latitude != null && longitude != null
}

enum class MessageDirection { INCOMING, OUTGOING, NOTE }

/** Who wrote a message stored in the app. */
enum class MessageAuthor(val label: String) {
    CUSTOMER("Customer"),
    OWNER("Owner"),
    AI("AI draft"),
    NOTE("Note"),
    SYSTEM("System"),
}

/** How the app obtained the message. Nothing here means WhatsApp actually delivered anything. */
enum class MessageSource(val label: String) {
    MANUAL("Entered manually"),
    NOTIFICATION("Captured from a WhatsApp notification"),
    SIMULATION("Sandbox test message (not real WhatsApp)"),
    APP("Created in app"),
}

/** For OUTGOING messages: the honest delivery state as far as the app can know. */
enum class OutgoingState(val label: String) {
    NONE(""),
    DRAFT("Draft — not sent"),
    HANDED_TO_WHATSAPP("Opened in WhatsApp — sending not confirmed"),
    SIMULATED("Simulation only — not sent"),
    DISCARDED("Discarded — not sent"),
}

data class Conversation(
    val id: Long,
    val customerPhone: String,
    val customerName: String,
    val lastMessagePreview: String,
    val lastMessageAt: Long,
    val unreadCount: Int,
    val createdAt: Long = 0,
    /** Per-conversation AI switch; the global AI pause always overrides it. */
    val aiEnabled: Boolean = true,
    /** The owner has taken over this chat. AI stays silent until the owner explicitly resumes it. */
    val manualTakeover: Boolean = false,
    val takeoverAt: Long? = null,
    /** Send lock: who may produce the next reply, and until when. Prevents AI and owner replying at once. */
    val sendLockHolder: SendLockHolder = SendLockHolder.NONE,
    val sendLockUntil: Long = 0,
    /** Display name seen in WhatsApp notifications (may differ from the stored name). */
    val notificationTitle: String? = null,
    /** Serialized AI agent session; empty when none. */
    val agentState: String = "",
    /** Human-in-the-loop workflow state (10-state machine). */
    val workflowState: ConversationWorkflowState = ConversationWorkflowState.AI_ACTIVE,
    val failedUnderstandCount: Int = 0,
    val takeoverReason: String = "",
    val assignedAgentName: String? = null,
    val takeoverBy: String? = null,
    val lastCompletedStep: String = "",
    val activeIncidentKey: String? = null,
    val linkedOrderId: Long? = null,
) {
    fun lockHeldBy(now: Long): SendLockHolder = if (now < sendLockUntil) sendLockHolder else SendLockHolder.NONE
    val canAiRespond: Boolean get() = aiEnabled && !manualTakeover && workflowState in ConversationWorkflowState.aiAllowedStates
}

enum class SendLockHolder { NONE, OWNER, AI }

data class Message(
    val id: Long,
    val conversationId: Long,
    val direction: MessageDirection,
    val body: String,
    val createdAt: Long,
    val author: MessageAuthor = when (direction) {
        MessageDirection.INCOMING -> MessageAuthor.CUSTOMER
        MessageDirection.OUTGOING -> MessageAuthor.OWNER
        MessageDirection.NOTE -> MessageAuthor.NOTE
    },
    val source: MessageSource = MessageSource.APP,
    val outgoingState: OutgoingState = OutgoingState.NONE,
)

enum class KitchenEventType(val label: String) {
    OPENED("Kitchen opened"),
    CLOSED("Kitchen closed"),
    READY_COMMAND("READY command"),
    READY_MANUAL("Marked ready manually"),
    NOTE("Note"),
}

data class KitchenEvent(
    val id: Long,
    val type: KitchenEventType,
    val orderId: Long?,
    val source: String,
    val details: String,
    val at: Long,
)

enum class AutomationEventStatus(val label: String) {
    RECEIVED("Received"),
    PROCESSED("Processed"),
    IGNORED("Ignored"),
    REJECTED("Rejected"),
    NEEDS_REVIEW("Needs manual review"),
    DUPLICATE("Duplicate"),
}

data class AutomationEvent(
    val id: Long,
    val type: String,
    val dedupeKey: String,
    val status: AutomationEventStatus,
    val summary: String,
    val orderId: Long?,
    val at: Long,
)

enum class AuditCategory { SETTINGS, SECURITY, INTEGRATION, KITCHEN, ORDER, MENU, DELIVERY, CONVERSATION, BACKUP, SYSTEM, CUSTOMER, AI, AUTOMATION, PAYMENT, TAKEOVER, NOTIFICATION }

data class AuditEntry(
    val id: Long,
    val timestamp: Long,
    val category: AuditCategory,
    val action: String,
    val details: String,
)

enum class ReportRange(val label: String, val days: Int) {
    TODAY("Today", 1),
    LAST_7_DAYS("7 days", 7),
    LAST_30_DAYS("30 days", 30),
}

data class TopItem(val name: String, val quantity: Int, val revenuePaise: Long)

data class ReportSummary(
    val range: ReportRange,
    val totalOrders: Int,
    val deliveredOrders: Int,
    val cancelledOrders: Int,
    val activeOrders: Int,
    val revenuePaise: Long,
    val averageOrderValuePaise: Long,
    val topItems: List<TopItem>,
    val ordersBySource: Map<OrderSource, Int>,
    val verifiedTurnoverPaise: Long = 0,
    val paidOrders: Int = 0,
    val unpaidOrders: Int = 0,
    val porterBookingsCount: Int = 0,
)
