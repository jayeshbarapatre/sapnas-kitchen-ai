package com.sapnaskitchen.aiagent.integrations.openai

import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import okhttp3.Request
import javax.inject.Inject

/**
 * Verifies the key with GET /v1/models — an authenticated, read-only call that consumes no tokens.
 */
class OpenAiConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val endpoints: IntegrationEndpoints,
) : ConnectionTester {
    override val type = IntegrationType.OPENAI

    override suspend fun test(): ConnectionTestResult {
        val key = credentials.get(CredentialKey.OPENAI_API_KEY)
            ?: return ConnectionTestResult(false, "No OpenAI API key saved.")
        val request = Request.Builder()
            .url("${endpoints.openAi.trimEnd('/')}/v1/models")
            .header("Authorization", "Bearer $key")
            .get()
            .build()
        val result = try {
            http.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return networkFailure(e)
        }
        if (!result.isSuccessful) return httpFailure("OpenAI", result)
        val models = (parseJsonObject(result.body)?.get("data") as? JsonArray)?.size
        return ConnectionTestResult(
            true,
            if (models != null) "OpenAI accepted the key · $models models available." else "OpenAI accepted the key.",
        )
    }
}
