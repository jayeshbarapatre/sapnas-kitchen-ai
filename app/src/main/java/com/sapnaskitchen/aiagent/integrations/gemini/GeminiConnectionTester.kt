package com.sapnaskitchen.aiagent.integrations.gemini

import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import javax.inject.Inject

/**
 * Verifies the key with GET /v1beta/models (authenticated, read-only, consumes no tokens) and checks that the
 * selected model is actually offered to this key. Only a real 200 response with the model present counts as success.
 */
class GeminiConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settings: SettingsRepository,
    private val endpoints: IntegrationEndpoints,
) : ConnectionTester {
    override val type = IntegrationType.GEMINI

    override suspend fun test(): ConnectionTestResult {
        val key = credentials.get(CredentialKey.GEMINI_API_KEY)
            ?: return ConnectionTestResult(false, "No Gemini API key saved.")
        val model = settings.integrationConfig.first().geminiModel.ifBlank { IntegrationConfig.DEFAULT_GEMINI_MODEL }
        val request = Request.Builder()
            .url("${endpoints.gemini.trimEnd('/')}/v1beta/models?pageSize=1000")
            .header("x-goog-api-key", key)
            .get()
            .build()
        val result = try {
            http.execute(request, maxBodyChars = 256_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return networkFailure(e)
        }
        if (!result.isSuccessful) return httpFailure("Gemini", result)
        val ids = (parseJsonObject(result.body)?.get("models") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.removePrefix("models/") }
        return if (model in ids) ConnectionTestResult(true, "Gemini accepted the key · model $model is available.")
        else ConnectionTestResult(false, "Gemini accepted the key, but model \"$model\" is not available to it. Choose another model in AI provider settings.")
    }
}
