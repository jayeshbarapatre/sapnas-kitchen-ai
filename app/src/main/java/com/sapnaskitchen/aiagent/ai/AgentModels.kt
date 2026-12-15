package com.sapnaskitchen.aiagent.ai

import kotlinx.serialization.Serializable

/** Reply language. Detected per message; replies are written from Kotlin templates in this language. */
@Serializable
enum class Lang(val label: String) { EN("English"), HINGLISH("Hinglish"), HI("Hindi"), GU("Gujarati") }

@Serializable
enum class AiIntent {
    GREETING, MENU_QUESTION, PRICE_QUESTION, ORDER_ITEMS, PROVIDE_DETAILS, CONFIRM_YES, CONFIRM_NO,
    DELIVERY_TIME_QUESTION, EARLY_DELIVERY_REQUEST, CANCEL, COMPLAINT, OTHER
}

@Serializable
data class ExtractedItem(val name: String, val quantity: Int = 1)

/**
 * Structured understanding of ONE customer message. This is all the language model is trusted with:
 * it extracts what the customer said. Prices, availability, totals, confirmation and delivery promises are decided
 * by Kotlin rules ([AgentBrain]) using local data.
 */
@Serializable
data class AiUnderstanding(
    val intent: AiIntent = AiIntent.OTHER,
    val language: Lang = Lang.EN,
    val items: List<ExtractedItem> = emptyList(),
    val customerName: String? = null,
    val address: String? = null,
    val earlyDeliveryNote: String? = null,
    /** The model thinks a human should handle this (complaint, unclear, sensitive). */
    val needsHuman: Boolean = false,
    /** 0..1 */
    val confidence: Double = 1.0,
)

@Serializable
enum class AgentStage { IDLE, COLLECTING, AWAITING_CONFIRMATION, SUBMITTED, ESCALATED }

/** Per-conversation state of the order being collected. Persisted with the conversation (live) or in memory (simulation). */
@Serializable
data class AgentSession(
    val stage: AgentStage = AgentStage.IDLE,
    /** menuItemId → quantity */
    val items: Map<Long, Int> = emptyMap(),
    val customerName: String? = null,
    val address: String? = null,
    val language: Lang = Lang.EN,
    val priorityNote: String? = null,
    /** Order created after the customer said yes. */
    val orderId: Long? = null,
    val turns: Int = 0,
)

/** Side effects the brain asks for. The runner applies them through the normal use cases (or simulates them). */
sealed interface AgentEffect {
    /** Customer explicitly confirmed the summary: create the order (status decided by owner rules). */
    data class SubmitOrder(val session: AgentSession) : AgentEffect
    data class RecordPriorityRequest(val note: String) : AgentEffect
    data class Escalate(val reason: String) : AgentEffect
}

data class AgentDecision(
    val session: AgentSession,
    val reply: String,
    val effects: List<AgentEffect> = emptyList(),
)

/** What the model call returned. */
sealed interface ModelResult {
    data class Understood(val understanding: AiUnderstanding, val tokensUsed: Int = 0) : ModelResult
    data class Failed(
        val message: String,
        val networkError: Boolean = false,
        val httpCode: Int? = null,
        /** Provider error status, e.g. Google's RESOURCE_EXHAUSTED. */
        val providerStatus: String? = null,
        val tokensUsed: Int = 0,
    ) : ModelResult
}

/**
 * Deterministic safety net, independent of the AI provider: a customer who asks for a person always reaches one.
 */
object HumanRequest {
    private val phrases = listOf(
        "human", "real person", "a person", "talk to someone", "speak to someone", "owner", "manager", "call me",
        "customer care", "insaan", "aadmi se", "owner se", "malik", "baat karni", "baat karao", "phone karo",
        "call karo", "इंसान", "मालिक", "बात करनी", "बात कराओ", "फोन करो", "માલિક", "વાત કરવી", "વાત કરાવો", "ફોન કરો",
    )

    fun isRequested(message: String): Boolean {
        val m = " " + message.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
        return phrases.any { p -> if (p.all { it.code < 128 }) m.contains(" $p ") else m.contains(p) }
    }
}
