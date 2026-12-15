package com.sapnaskitchen.aiagent.integrations.porter

import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

/**
 * Verifies Porter partner-API access by requesting a fare quote (no booking is created)
 * from the fixed pickup point to a point ~1 km north. Only an HTTP 2xx response counts as success.
 * Porter's partner API is available to business accounts on request; base URL and key come from Porter.
 */
class PorterConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
) : ConnectionTester {
    override val type = IntegrationType.PORTER

    override suspend fun test(): ConnectionTestResult {
        val key = credentials.get(CredentialKey.PORTER_API_KEY)
            ?: return ConnectionTestResult(false, "No Porter API key saved.")
        val config = settingsRepository.integrationConfig.first()
        val settings = settingsRepository.settings.first()
        val lat = settings.pickupLatitude
        val lng = settings.pickupLongitude
        if (lat == null || lng == null) {
            return ConnectionTestResult(false, "Add pickup coordinates in Business profile before testing Porter.")
        }
        val mobile = PhoneValidator.normalizeIndianMobile(settings.effectivePorterContact)?.removePrefix("+91")
            ?: return ConnectionTestResult(false, "Business number is invalid.")
        val body = buildJsonObject {
            putJsonObject("pickup_details") { put("lat", lat); put("lng", lng) }
            putJsonObject("drop_details") { put("lat", lat + 0.009); put("lng", lng) }
            putJsonObject("customer") {
                put("name", settings.businessName)
                putJsonObject("mobile") { put("country_code", "+91"); put("number", mobile) }
            }
        }.toString()
        val request = Request.Builder()
            .url("${config.porterBaseUrl.trim().trimEnd('/')}/v1/get_quote")
            .header("x-api-key", key)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val result = try {
            http.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            return ConnectionTestResult(false, "Porter base URL is not a valid URL.")
        } catch (e: Exception) {
            return networkFailure(e)
        }
        return if (result.isSuccessful) ConnectionTestResult(true, "Porter returned a fare quote (HTTP ${result.code}).")
        else httpFailure("Porter", result)
    }
}
