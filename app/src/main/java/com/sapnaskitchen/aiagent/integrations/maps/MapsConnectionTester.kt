package com.sapnaskitchen.aiagent.integrations.maps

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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import javax.inject.Inject

/**
 * Verifies the key with one Geocoding API request for a public landmark.
 * Google returns HTTP 200 even for bad keys, so the JSON "status" field decides the outcome.
 */
class MapsConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val endpoints: IntegrationEndpoints,
) : ConnectionTester {
    override val type = IntegrationType.MAPS

    override suspend fun test(): ConnectionTestResult {
        val key = credentials.get(CredentialKey.MAPS_API_KEY)
            ?: return ConnectionTestResult(false, "No Google Maps API key saved.")
        val url = "${endpoints.googleMaps.trimEnd('/')}/maps/api/geocode/json".toHttpUrl().newBuilder()
            .addQueryParameter("address", "Gateway of India, Mumbai")
            .addQueryParameter("key", key)
            .build()
        val result = try {
            http.execute(Request.Builder().url(url).get().build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return networkFailure(e)
        }
        if (!result.isSuccessful) return httpFailure("Google Maps", result)
        val json = parseJsonObject(result.body)
            ?: return ConnectionTestResult(false, "Google Maps returned an unreadable response.")
        val status = json["status"]?.jsonPrimitive?.contentOrNull
        val error = json["error_message"]?.jsonPrimitive?.contentOrNull
        return when (status) {
            "OK", "ZERO_RESULTS" -> ConnectionTestResult(true, "Geocoding API accepted the key (status $status).")
            "REQUEST_DENIED" -> ConnectionTestResult(false, "Google denied the request. ${error ?: "Check the key and that the Geocoding API is enabled with billing."}")
            "OVER_QUERY_LIMIT", "OVER_DAILY_LIMIT" -> ConnectionTestResult(false, "Quota exceeded or billing not enabled. ${error.orEmpty()}".trim())
            null -> ConnectionTestResult(false, "Google Maps response did not include a status.")
            else -> ConnectionTestResult(false, "Geocoding returned $status. ${error.orEmpty()}".trim())
        }
    }
}
