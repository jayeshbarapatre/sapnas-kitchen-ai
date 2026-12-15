package com.sapnaskitchen.aiagent.domain.usecase

import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Which credential each integration needs. */
fun IntegrationType.credentialKey(): CredentialKey = when (this) {
    IntegrationType.OPENAI -> CredentialKey.OPENAI_API_KEY
    IntegrationType.GEMINI -> CredentialKey.GEMINI_API_KEY
    IntegrationType.MAPS -> CredentialKey.MAPS_API_KEY
    IntegrationType.WHATSAPP -> CredentialKey.WHATSAPP_ACCESS_TOKEN
    IntegrationType.PORTER -> CredentialKey.PORTER_API_KEY
    IntegrationType.BACKEND -> CredentialKey.BACKEND_API_TOKEN
}

/**
 * Derives the honest health of every integration.
 * CONNECTED is only possible when a stored *successful real test* exists and nothing is missing.
 */
fun buildIntegrationHealth(
    configured: Set<CredentialKey>,
    config: IntegrationConfig,
    settings: OwnerSettings,
    results: Map<IntegrationType, StoredTestResult>,
): List<IntegrationHealth> = IntegrationType.entries.map { type ->
    val missing = buildList {
        when (type) {
            IntegrationType.OPENAI ->
                if (CredentialKey.OPENAI_API_KEY !in configured) add("OpenAI API key")
            IntegrationType.GEMINI ->
                if (CredentialKey.GEMINI_API_KEY !in configured) add("Gemini API key")
            IntegrationType.MAPS ->
                if (CredentialKey.MAPS_API_KEY !in configured) add("Google Maps API key")
            IntegrationType.WHATSAPP -> {
                if (CredentialKey.WHATSAPP_ACCESS_TOKEN !in configured) add("WhatsApp Cloud API access token")
                if (config.whatsAppPhoneNumberId.isBlank()) add("WhatsApp phone number ID")
            }
            IntegrationType.PORTER -> {
                if (CredentialKey.PORTER_API_KEY !in configured) add("Porter API key")
                if (config.porterBaseUrl.isBlank()) add("Porter API base URL")
                if (!settings.hasPickupCoordinates) add("Pickup coordinates (Business profile)")
            }
            IntegrationType.BACKEND -> {
                if (CredentialKey.BACKEND_API_TOKEN !in configured) add("Owner backend API token")
                if (config.backendBaseUrl.isBlank()) add("Cloud backend URL")
            }
        }
    }
    val stored = results[type]
    val state = when {
        missing.isNotEmpty() -> ConnectionState.NOT_CONFIGURED
        stored == null -> ConnectionState.NOT_TESTED
        stored.success -> ConnectionState.CONNECTED
        else -> ConnectionState.FAILED
    }
    IntegrationHealth(
        type = type,
        state = state,
        message = if (missing.isEmpty()) stored?.message else null,
        lastCheckedAt = if (missing.isEmpty()) stored?.checkedAt else null,
        missingItems = missing,
        networkError = missing.isEmpty() && stored?.success == false && stored.networkError,
    )
}

class ObserveIntegrationHealthUseCase @Inject constructor(
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val statusRepository: IntegrationStatusRepository,
) {
    operator fun invoke(): Flow<List<IntegrationHealth>> = combine(
        credentials.configuredKeys,
        settingsRepository.integrationConfig,
        settingsRepository.settings,
        statusRepository.results,
    ) { keys, config, settings, results -> buildIntegrationHealth(keys, config, settings, results) }
}

class TestIntegrationUseCase @Inject constructor(
    private val testers: Set<@JvmSuppressWildcards ConnectionTester>,
    private val statusRepository: IntegrationStatusRepository,
    private val audit: AuditRepository,
) {
    suspend operator fun invoke(type: IntegrationType): ConnectionTestResult {
        val tester = testers.firstOrNull { it.type == type }
            ?: return ConnectionTestResult(false, "No tester available for ${type.displayName}")
        val result = try {
            tester.test()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConnectionTestResult(false, "Unexpected error: ${e.message ?: e.javaClass.simpleName}")
        }
        statusRepository.record(type, result)
        audit.log(
            AuditCategory.INTEGRATION,
            if (result.success) "${type.displayName} test succeeded" else "${type.displayName} test failed",
            result.message,
        )
        return result
    }
}

/**
 * Saving or removing a credential always invalidates the previous test result,
 * and removing one switches off any automation that depends on it.
 */
class ManageCredentialsUseCase @Inject constructor(
    private val credentials: CredentialRepository,
    private val statusRepository: IntegrationStatusRepository,
    private val settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
) {
    suspend fun save(type: IntegrationType, secret: String) {
        credentials.save(type.credentialKey(), secret.trim())
        statusRepository.clear(type)
        audit.log(AuditCategory.SECURITY, "${type.displayName} credential saved", "Stored encrypted with Android Keystore")
    }

    suspend fun remove(type: IntegrationType) {
        credentials.remove(type.credentialKey())
        statusRepository.clear(type)
        disableDependentAutomation(type)
        audit.log(AuditCategory.SECURITY, "${type.displayName} credential removed")
    }

    suspend fun updateConfig(type: IntegrationType, transform: (IntegrationConfig) -> IntegrationConfig) {
        settingsRepository.updateIntegrationConfig(transform)
        statusRepository.clear(type)
        audit.log(AuditCategory.INTEGRATION, "${type.displayName} configuration updated")
    }

    suspend fun hasCredential(type: IntegrationType): Boolean =
        type.credentialKey() in credentials.configuredKeys.first()

    private suspend fun disableDependentAutomation(type: IntegrationType) {
        when (type) {
            IntegrationType.OPENAI, IntegrationType.GEMINI, IntegrationType.WHATSAPP -> settingsRepository.update {
                if (it.aiStatus == AiStatus.ACTIVE) it.copy(aiStatus = AiStatus.PAUSED) else it
            }
            IntegrationType.PORTER -> settingsRepository.update { it.copy(porterAutomationEnabled = false) }
            IntegrationType.MAPS, IntegrationType.BACKEND -> Unit
        }
    }
}
