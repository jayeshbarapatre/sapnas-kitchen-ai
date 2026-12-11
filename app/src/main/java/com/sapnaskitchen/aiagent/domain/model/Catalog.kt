package com.sapnaskitchen.aiagent.domain.model

data class MenuItem(
    val id: Long = 0,
    val name: String,
    val description: String,
    val category: String,
    val pricePaise: Long,
    val isVeg: Boolean,
    val isAvailable: Boolean,
    val prepTimeMinutes: Int,
)

enum class MessageDirection { INCOMING, OUTGOING, NOTE }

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
)

data class Message(
    val id: Long,
    val conversationId: Long,
    val direction: MessageDirection,
    val body: String,
    val createdAt: Long,
)

enum class AuditCategory { SETTINGS, SECURITY, INTEGRATION, KITCHEN, ORDER, MENU, DELIVERY, CONVERSATION, BACKUP, SYSTEM }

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
)
