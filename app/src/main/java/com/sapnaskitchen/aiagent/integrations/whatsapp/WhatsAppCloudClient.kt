package com.sapnaskitchen.aiagent.integrations.whatsapp

import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

sealed interface WhatsAppSendResult {
    data class Sent(val messageId: String) : WhatsAppSendResult
    data class SandboxSimulated(val sandboxId: String) : WhatsAppSendResult
    data class NotConfigured(val missing: String) : WhatsAppSendResult
    data class Failed(val error: String, val networkError: Boolean = false) : WhatsAppSendResult
}

/**
 * Official WhatsApp Business Cloud API sender (`POST /{graphVersion}/{phoneNumberId}/messages`).
 * Never fakes a Meta `Sent` result: returns [WhatsAppSendResult.Sent] only when Meta returns 2xx + `messages[0].id`.
 */
@Singleton
class WhatsAppCloudClient @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val endpoints: IntegrationEndpoints,
) {
    suspend fun isConfigured(): Boolean {
        val token = credentials.get(CredentialKey.WHATSAPP_ACCESS_TOKEN)
        val cfg = settingsRepository.integrationConfig.first()
        return !token.isNullOrBlank() && cfg.whatsAppPhoneNumberId.isNotBlank()
    }

    suspend fun sendText(
        recipientPhone: String,
        body: String,
        sandboxMode: Boolean = false,
    ): WhatsAppSendResult {
        val phone = PhoneValidator.normalizeIndianMobile(recipientPhone)
            ?: return WhatsAppSendResult.Failed("Invalid recipient phone number: $recipientPhone")
        val token = credentials.get(CredentialKey.WHATSAPP_ACCESS_TOKEN)
        val cfg = settingsRepository.integrationConfig.first()
        if (token.isNullOrBlank() || cfg.whatsAppPhoneNumberId.isBlank()) {
            if (sandboxMode) {
                return WhatsAppSendResult.SandboxSimulated("SANDBOX-${System.currentTimeMillis()}")
            }
            val missing = buildList {
                if (token.isNullOrBlank()) add("WhatsApp access token")
                if (cfg.whatsAppPhoneNumberId.isBlank()) add("Phone Number ID")
            }.joinToString(" + ")
            return WhatsAppSendResult.NotConfigured(missing)
        }

        val payload = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("recipient_type", "individual")
            put("to", phone.removePrefix("+"))
            put("type", "text")
            putJsonObject("text") {
                put("preview_url", true)
                put("body", body)
            }
        }.toString()

        val url = "${endpoints.metaGraph.trimEnd('/')}/${cfg.whatsAppGraphApiVersion}/${cfg.whatsAppPhoneNumberId.trim()}/messages"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        val response = try {
            http.execute(req)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val nf = networkFailure(e)
            return WhatsAppSendResult.Failed(nf.message, networkError = true)
        }

        if (!response.isSuccessful) {
            val hf = httpFailure("WhatsApp Cloud API", response)
            return WhatsAppSendResult.Failed(hf.message, networkError = false)
        }

        val json = parseJsonObject(response.body)
        val wamid = json?.get("messages")?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
        return if (!wamid.isNullOrBlank()) {
            WhatsAppSendResult.Sent(wamid)
        } else {
            WhatsAppSendResult.Failed("Meta Cloud API returned 200 without message id")
        }
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
