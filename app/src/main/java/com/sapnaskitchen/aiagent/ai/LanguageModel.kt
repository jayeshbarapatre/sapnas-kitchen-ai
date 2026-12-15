package com.sapnaskitchen.aiagent.ai

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.extractErrorMessage
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

/** Turns one customer message into a structured [AiUnderstanding]. Never decides prices or promises. */
interface LanguageModel {
    val name: String
    suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession): ModelResult
}

/**
 * Offline, rule-based understanding used for simulation and testing. Needs no API key and makes no network calls.
 * It is intentionally simple; it is NOT a replacement for a real model in production.
 */
class SimulatedLanguageModel @Inject constructor() : LanguageModel {
    override val name = "Simulation (offline rules)"

    override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession): ModelResult =
        ModelResult.Understood(analyze(message, menu, session))

    companion object {
        private val HINGLISH = setOf("chahiye", "chaiye", "hai", "kya", "kitna", "kitne", "mujhe", "bhai", "bhaiya", "haan", "nahi",
            "jaldi", "kab", "aayega", "ayega", "mera", "naam", "dena", "bhejo", "karo", "kijiye", "ji", "accha", "theek", "thik")
        private val YES = setOf("yes", "y", "ok", "okay", "confirm", "confirmed", "haan", "ha", "han", "hanji", "ji", "done", "sure",
            "हाँ", "हां", "जी", "હા", "હાં", "barabar", "theek", "thik")
        private val NO = setOf("no", "nahi", "nah", "change", "नहीं", "ના", "badlo")
        private val GREET = setOf("hi", "hello", "hey", "namaste", "namaskar", "kem", "jai", "नमस्ते", "નમસ્તે", "હેલો")
        private val NUMBER_WORDS = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "ek" to 1, "do" to 2,
            "teen" to 3, "char" to 4, "paanch" to 5, "બે" to 2, "એક" to 1, "दो" to 2, "एक" to 1)

        fun detectLanguage(text: String): Lang = when {
            text.any { it in '઀'..'૿' } -> Lang.GU
            text.any { it in 'ऀ'..'ॿ' } -> Lang.HI
            MenuMatcher.normalize(text).split(' ').any { it in HINGLISH } -> Lang.HINGLISH
            else -> Lang.EN
        }

        fun analyze(message: String, menu: List<MenuItem>, session: AgentSession): AiUnderstanding {
            val lang = detectLanguage(message)
            val n = MenuMatcher.normalize(message)
            val words = n.split(' ').filter { it.isNotEmpty() }
            val has = { keys: Collection<String> -> words.any { it in keys } }
            // Whole words/phrases for Latin text ("bad" must not match "Ahmedabad"); substring for Indic stems.
            val padded = " $n "
            val contains = { keys: Collection<String> ->
                keys.any { k -> if (k.all { it.code < 128 }) padded.contains(" $k ") else n.contains(k) }
            }

            val items = extractItems(n, menu)
            val name = Regex("(?:my name is|name is|i am|this is|naam)\\s+([\\p{L} ]{2,40})", RegexOption.IGNORE_CASE)
                .find(message)?.groupValues?.get(1)?.replace(Regex("\\s+(hai|he|che|છે|है)\\s*$"), "")?.trim()
            val addressMatch = Regex("(?:address|addr|pata|સરનામું|पता)\\s*[:\\-]?\\s*(.{10,})", RegexOption.IGNORE_CASE).find(message)
                ?.groupValues?.get(1)?.trim()

            val complaint = contains(listOf("complain", "bad", "cold food", "late", "refund", "kharab", "ganda", "worst", "angry", "kharaab"))
            val early = contains(listOf("early", "earlier", "jaldi", "fast", "urgent", "asap", "जल्दी", "વહેલ", "જલ્દી"))
            val eta = contains(listOf("when", "kab", "how long", "time", "kitni der", "कब", "ક્યારે"))
            val menuQ = contains(listOf("menu", "what do you have", "kya hai", "मेनू", "મેનુ", "dishes"))
            val priceQ = contains(listOf("price", "rate", "kitna", "kitne", "cost", "how much", "कितना", "કેટલા", "keemat"))
            val cancel = contains(listOf("cancel", "don t want", "nahi chahiye", "रद्द", "રદ"))
            // "Which chicken dishes do you have?" names dishes but is a question, not an order.
            val asking = (message.contains('?') || contains(listOf("which", "what", "do you have", "kaunsa", "konsa", "kaun sa", "kya kya", "कौन", "કયા", "કઈ"))) &&
                !contains(listOf("want", "chahiye", "order", "give", "send me", "add", "joie", "जोइए", "चाहिए", "જોઈએ")) &&
                words.none { w -> w.toIntOrNull() != null }

            // Free text answering a question we just asked.
            val awaitingName = session.stage == AgentStage.COLLECTING && session.items.isNotEmpty() && session.customerName == null
            val awaitingAddress = session.stage == AgentStage.COLLECTING && session.items.isNotEmpty() && session.customerName != null && session.address == null
            val plainName = if (awaitingName && name == null && items.isEmpty() && words.size in 1..4) message.trim() else null
            val plainAddress = if (awaitingAddress && addressMatch == null && items.isEmpty() && message.trim().length >= 10) message.trim() else null

            val intent = when {
                complaint -> AiIntent.COMPLAINT
                cancel -> AiIntent.CANCEL
                early -> AiIntent.EARLY_DELIVERY_REQUEST
                session.stage == AgentStage.AWAITING_CONFIRMATION && items.isEmpty() && has(YES) -> AiIntent.CONFIRM_YES
                session.stage == AgentStage.AWAITING_CONFIRMATION && items.isEmpty() && has(NO) -> AiIntent.CONFIRM_NO
                priceQ && !has(listOf("chahiye", "want", "order")) -> AiIntent.PRICE_QUESTION
                asking && (items.isNotEmpty() || menuQ) -> AiIntent.MENU_QUESTION
                items.isNotEmpty() -> AiIntent.ORDER_ITEMS
                menuQ -> AiIntent.MENU_QUESTION
                eta -> AiIntent.DELIVERY_TIME_QUESTION
                name != null || addressMatch != null || plainName != null || plainAddress != null -> AiIntent.PROVIDE_DETAILS
                has(GREET) -> AiIntent.GREETING
                session.stage == AgentStage.SUBMITTED && has(YES) -> AiIntent.CONFIRM_YES
                else -> AiIntent.OTHER
            }
            return AiUnderstanding(
                intent = intent,
                language = lang,
                items = items,
                customerName = name ?: plainName,
                address = addressMatch ?: plainAddress,
                earlyDeliveryNote = if (early) message.trim().take(200) else null,
                needsHuman = intent == AiIntent.COMPLAINT,
                confidence = if (intent == AiIntent.OTHER) 0.3 else 0.9,
            )
        }

        private fun extractItems(normalized: String, menu: List<MenuItem>): List<ExtractedItem> {
            val words = normalized.split(' ')
            val live = menu.filter { !it.isArchived }
            val nameWords = live.associateWith { item -> MenuMatcher.normalize(item.name).split(' ').filter { it.length >= 3 } }
            fun matches(w: String, key: String) = w == key || (key.length >= 5 && w.startsWith(key.dropLast(1)))
            fun find(item: MenuItem, keys: List<String>): ExtractedItem? {
                if (keys.isEmpty()) return null
                val idx = words.indexOfFirst { w -> keys.any { matches(w, it) } }
                if (idx < 0) return null
                val span = nameWords.getValue(item).size
                val start = (idx - span - 1).coerceAtLeast(0)
                val qty = (start until idx).reversed().firstNotNullOfOrNull { i ->
                    words[i].toIntOrNull()?.takeIf { it in 1..50 } ?: NUMBER_WORDS[words[i]]
                } ?: 1
                return ExtractedItem(item.name, qty)
            }
            // Words that only this dish has ("dry", "tikka") decide which dish is meant; a word shared with other
            // dishes ("chicken") must not change "Chicken Tikka" when the customer says "3 chicken dry".
            val byDistinctive = live.mapNotNull { item ->
                val others = nameWords.filterKeys { it != item }.values.flatten().toSet()
                find(item, nameWords.getValue(item).filter { it !in others })
            }
            if (byDistinctive.isNotEmpty()) return byDistinctive
            // Only shared words mentioned ("chicken dishes"): every dish with that word is meant.
            return live.mapNotNull { find(it, nameWords.getValue(it)) }
        }
    }
}

/**
 * Real OpenAI adapter (Chat Completions with a strict JSON schema). The key is read from the encrypted credential
 * vault at call time and is never logged. Failures are reported as [ModelResult.Failed] — never faked.
 */
class OpenAiLanguageModel @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settings: SettingsRepository,
    private val endpoints: IntegrationEndpoints,
) : LanguageModel {
    override val name = "OpenAI"

    override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession): ModelResult {
        val key = credentials.get(CredentialKey.OPENAI_API_KEY) ?: return ModelResult.Failed("No OpenAI API key saved.")
        val model = settings.integrationConfig.first().openAiModel.ifBlank { "gpt-4o-mini" }
        val body = buildRequest(model, message, menu, session).toString()
        val request = Request.Builder()
            .url("${endpoints.openAi.trimEnd('/')}/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val result = try {
            http.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return ModelResult.Failed("Network error: ${e.message ?: e.javaClass.simpleName}", networkError = true)
        } catch (e: Exception) {
            return ModelResult.Failed("Unexpected error: ${e.javaClass.simpleName}")
        }
        if (!result.isSuccessful) {
            return ModelResult.Failed("OpenAI HTTP ${result.code}" + (extractErrorMessage(result.body)?.let { ": $it" } ?: ""))
        }
        return parseResponse(result.body)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

        fun systemPrompt(menu: List<MenuItem>, session: AgentSession): String = buildString {
            appendLine("You read WhatsApp messages sent to a home kitchen and extract structured data. You do NOT write replies.")
            appendLine("Customers write in English, Hindi, Hinglish (Hindi in Latin letters) or Gujarati. Set 'language' to the language of the message.")
            appendLine("Only list dishes the customer asked for, using the closest dish name from this menu (never invent dishes or prices):")
            menu.filter { !it.isArchived }.forEach { appendLine("- ${it.name}") }
            appendLine("Current order stage: ${session.stage}. If the stage is AWAITING_CONFIRMATION, 'yes/haan/ok' means CONFIRM_YES.")
            appendLine("Use EARLY_DELIVERY_REQUEST when they want delivery sooner. Set needsHuman for complaints, refunds, abuse, or when the customer asks for a person, the owner, a manager or a call. If the message is unclear, set a low confidence instead.")
            appendLine("confidence is 0..1. Use null for unknown fields.")
        }

        fun buildRequest(model: String, message: String, menu: List<MenuItem>, session: AgentSession): JsonObject = buildJsonObject {
            put("model", model)
            put("temperature", 0)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt(menu, session)) })
                add(buildJsonObject { put("role", "user"); put("content", message.take(2_000)) })
            }
            putJsonObject("response_format") {
                put("type", "json_schema")
                putJsonObject("json_schema") {
                    put("name", "customer_message")
                    put("strict", true)
                    put("schema", schema())
                }
            }
        }

        private fun nullableString() = buildJsonObject { putJsonArray("type") { add(kotlinx.serialization.json.JsonPrimitive("string")); add(kotlinx.serialization.json.JsonPrimitive("null")) } }

        fun schema(): JsonObject = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("intent") { put("type", "string"); put("enum", buildJsonArray { AiIntent.entries.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) } }) }
                putJsonObject("language") { put("type", "string"); put("enum", buildJsonArray { Lang.entries.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.name)) } }) }
                putJsonObject("items") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        put("additionalProperties", false)
                        putJsonObject("properties") {
                            putJsonObject("name") { put("type", "string") }
                            putJsonObject("quantity") { put("type", "integer") }
                        }
                        putJsonArray("required") { add(kotlinx.serialization.json.JsonPrimitive("name")); add(kotlinx.serialization.json.JsonPrimitive("quantity")) }
                    }
                }
                put("customerName", nullableString())
                put("address", nullableString())
                put("earlyDeliveryNote", nullableString())
                putJsonObject("needsHuman") { put("type", "boolean") }
                putJsonObject("confidence") { put("type", "number") }
            }
            putJsonArray("required") {
                listOf("intent", "language", "items", "customerName", "address", "earlyDeliveryNote", "needsHuman", "confidence")
                    .forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            }
        }

        fun parseResponse(body: String): ModelResult {
            val root = parseJsonObject(body) ?: return ModelResult.Failed("OpenAI returned an unreadable response.")
            val message = ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
                ?: return ModelResult.Failed("OpenAI response had no message.")
            message["refusal"]?.jsonPrimitive?.contentOrNull?.let { return ModelResult.Failed("OpenAI refused: ${it.take(120)}") }
            val content = message["content"]?.jsonPrimitive?.contentOrNull ?: return ModelResult.Failed("OpenAI response was empty.")
            return runCatching { json.decodeFromString(AiUnderstanding.serializer(), content) }
                .map { u -> ModelResult.Understood(u.copy(confidence = u.confidence.coerceIn(0.0, 1.0))) }
                .getOrElse { ModelResult.Failed("OpenAI output did not match the expected format.") }
        }
    }
}
