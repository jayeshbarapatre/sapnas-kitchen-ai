package com.sapnaskitchen.aiagent.integrations.whatsapp

import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import javax.inject.Inject

/**
 * Verifies WhatsApp Cloud API access by reading the configured business phone number
 * from the Meta Graph API. Read-only: no message is sent.
 */
class WhatsAppConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val endpoints: IntegrationEndpoints,
) : ConnectionTester {
    override val type = IntegrationType.WHATSAPP

    override suspend fun test(): ConnectionTestResult {
        val token = credentials.get(CredentialKey.WHATSAPP_ACCESS_TOKEN)
            ?: return ConnectionTestResult(false, "No WhatsApp access token saved.")
        val config = settingsRepository.integrationConfig.first()
        if (config.whatsAppPhoneNumberId.isBlank()) return ConnectionTestResult(false, "WhatsApp phone number ID is missing.")
        if (!GRAPH_VERSION.matches(config.whatsAppGraphApiVersion)) {
            return ConnectionTestResult(false, "Graph API version must look like v23.0")
        }
        val url = "${endpoints.metaGraph.trimEnd('/')}/${config.whatsAppGraphApiVersion}/${config.whatsAppPhoneNumberId.trim()}"
            .toHttpUrl().newBuilder()
            .addQueryParameter("fields", "display_phone_number,verified_name,quality_rating")
            .build()
        val result = try {
            http.execute(Request.Builder().url(url).header("Authorization", "Bearer $token").get().build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return networkFailure(e)
        }
        if (!result.isSuccessful) return httpFailure("WhatsApp (Meta Graph API)", result)
        val json = parseJsonObject(result.body)
        val number = json?.get("display_phone_number")?.jsonPrimitive?.contentOrNull
        val name = json?.get("verified_name")?.jsonPrimitive?.contentOrNull
        if (number == null) return ConnectionTestResult(false, "Meta responded but did not return a phone number. Check the phone number ID.")
        return ConnectionTestResult(true, "Connected to $number${if (name != null) " ($name)" else ""}.")
    }

    private companion object {
        val GRAPH_VERSION = Regex("^v\\d+\\.\\d+$")
    }
}
