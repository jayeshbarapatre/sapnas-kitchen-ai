package com.sapnaskitchen.aiagent.ai

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

/**
 * Google Gemini adapter (REST `models/{model}:generateContent`, JSON output mode).
 *
 * Token economy: one call per customer message, no conversation history, menu *names only* (no prices),
 * message truncated to [MAX_INPUT_CHARS], output capped by [IntegrationConfig.aiMaxOutputTokens].
 * Privacy: only the message text, the menu names and the order stage are sent — never the customer's phone number,
 * name on file or address history. The key travels in the `x-goog-api-key` header, never in the URL, and is never logged.
 * No retries here: the [AiGateway] decides what a failure means.
 */
class GeminiLanguageModel @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settings: SettingsRepository,
    private val endpoints: IntegrationEndpoints,
) : LanguageModel {
    override val name = "Google Gemini"

    override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession): ModelResult {
        val key = credentials.get(CredentialKey.GEMINI_API_KEY) ?: return ModelResult.Failed("No Gemini API key saved.")
        val config = settings.integrationConfig.first()
        val model = config.geminiModel.ifBlank { IntegrationConfig.DEFAULT_GEMINI_MODEL }
        val body = buildRequest(message, menu, session, config.aiMaxOutputTokens).toString()
        val request = Request.Builder()
            .url("${endpoints.gemini.trimEnd('/')}/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", key)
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
            return ModelResult.Failed("Gemini HTTP ${result.code}" + (extractErrorMessage(result.body)?.let { ": ${it.take(200)}" } ?: "") +
                (quotaIds(result.body).takeIf { it.isNotEmpty() }?.let { " [quota: ${it.joinToString()}]" } ?: ""),
                httpCode = result.code, providerStatus = errorStatus(result.body))
        }
        return parseResponse(result.body)
    }

    companion object {
        const val MAX_INPUT_CHARS = 1_000
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

        fun systemPrompt(menu: List<MenuItem>, session: AgentSession): String = buildString {
            append("Extract data from one WhatsApp message to a home chicken kitchen. Do not write a reply. ")
            append("Messages may be English, Hindi, Hinglish (Hindi in Latin letters) or Gujarati. ")
            append("Reply with ONLY a JSON object: {\"intent\":one of ")
            append(AiIntent.entries.joinToString("|"))
            append(",\"language\":one of ")
            append(Lang.entries.joinToString("|"))
            append(",\"items\":[{\"name\":dish name copied exactly from MENU,\"quantity\":int}],\"customerName\":string|null,")
            append("\"address\":string|null,\"earlyDeliveryNote\":string|null,\"needsHuman\":bool,\"confidence\":0..1}. ")
            append("Never invent dishes, prices, payment status or tracking links; dishes not in MENU go nowhere. ")
            append("needsHuman=true for complaints, refunds, abuse, or when the customer asks for a person, the owner, a manager or a call. If the message is unclear, set a low confidence instead. ")
            append("Stage=${session.stage}; if AWAITING_CONFIRMATION, yes/haan/ha/ok means CONFIRM_YES.\nMENU: ")
            append(menu.filter { !it.isArchived }.joinToString("; ") { it.name })
        }

        fun buildRequest(message: String, menu: List<MenuItem>, session: AgentSession, maxOutputTokens: Int): JsonObject = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { add(buildJsonObject { put("text", systemPrompt(menu, session)) }) } }
            putJsonArray("contents") {
                add(buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { add(buildJsonObject { put("text", message.take(MAX_INPUT_CHARS)) }) }
                })
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("maxOutputTokens", maxOutputTokens.coerceIn(64, 1_024))
                put("temperature", 0)
            }
        }

        /** quotaId values from a 429 body, e.g. "GenerateRequestsPerDayPerProjectPerModel-FreeTier". */
        fun quotaIds(body: String): List<String> {
            val details = ((parseJsonObject(body)?.get("error") as? JsonObject)?.get("details") as? JsonArray).orEmpty()
            return details.flatMap { d -> ((d as? JsonObject)?.get("violations") as? JsonArray).orEmpty() }
                .mapNotNull { (it as? JsonObject)?.get("quotaId")?.jsonPrimitive?.contentOrNull }
        }

        /** Google error status such as RESOURCE_EXHAUSTED or INVALID_ARGUMENT, if present. */
        fun errorStatus(body: String): String? =
            ((parseJsonObject(body)?.get("error") as? JsonObject)?.get("status"))?.jsonPrimitive?.contentOrNull

        fun parseResponse(body: String): ModelResult {
            val root = parseJsonObject(body) ?: return ModelResult.Failed("Gemini returned an unreadable response.")
            val usage = root["usageMetadata"] as? JsonObject
            val tokens = usage?.get("totalTokenCount")?.jsonPrimitive?.intOrNull ?: 0
            (root["promptFeedback"] as? JsonObject)?.get("blockReason")?.jsonPrimitive?.contentOrNull?.let {
                return ModelResult.Failed("Gemini blocked the message ($it).", tokensUsed = tokens)
            }
            val candidate = (root["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
                ?: return ModelResult.Failed("Gemini response had no answer.", tokensUsed = tokens)
            val finish = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
            val text = (((candidate["content"] as? JsonObject)?.get("parts") as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.get("text")?.jsonPrimitive?.contentOrNull
                ?: return ModelResult.Failed("Gemini response was empty (${finish ?: "no reason"}).", tokensUsed = tokens)
            val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            return runCatching { json.decodeFromString(AiUnderstanding.serializer(), cleaned) }
                .map { u -> ModelResult.Understood(u.copy(confidence = u.confidence.coerceIn(0.0, 1.0)), tokensUsed = tokens) as ModelResult }
                .getOrElse {
                    ModelResult.Failed(if (finish == "MAX_TOKENS") "Gemini answer was cut off by the output-token limit."
                    else "Gemini output did not match the expected format.", tokensUsed = tokens)
                }
        }
    }
}
