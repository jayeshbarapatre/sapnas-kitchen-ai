package com.sapnaskitchen.aiagent.domain.model

import kotlinx.serialization.Serializable

enum class IntegrationType(val displayName: String, val shortDescription: String) {
    OPENAI("OpenAI", "AI replies and order understanding"),
    MAPS("Google Maps / Geocoding", "Customer locations and distance checks"),
    WHATSAPP("WhatsApp", "Customer conversations"),
    PORTER("Porter", "Delivery booking"),
}

/** Secrets stored only in the Keystore-protected credential vault. */
enum class CredentialKey {
    OPENAI_API_KEY,
    MAPS_API_KEY,
    WHATSAPP_ACCESS_TOKEN,
    PORTER_API_KEY,
}

enum class ConnectionState(val label: String) {
    NOT_CONFIGURED("Not configured"),
    NOT_TESTED("Configured · not tested"),
    TESTING("Testing…"),
    CONNECTED("Connected"),
    FAILED("Connection failed"),
}

/** Non-secret integration settings. */
@Serializable
data class IntegrationConfig(
    val whatsAppPhoneNumberId: String = "",
    val whatsAppBusinessAccountId: String = "",
    val whatsAppGraphApiVersion: String = DEFAULT_GRAPH_VERSION,
    val porterBaseUrl: String = DEFAULT_PORTER_BASE_URL,
    /** Chat model used for message understanding. Editable by the owner. */
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
) {
    companion object {
        const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
        const val DEFAULT_GRAPH_VERSION = "v23.0"
        const val DEFAULT_PORTER_BASE_URL = "https://pfe-apigw.porter.in"
    }
}

/** Outcome of a real network test against a provider. */
data class ConnectionTestResult(
    val success: Boolean,
    val message: String,
    /** True when the device could not reach the provider at all (offline, DNS, timeout). */
    val networkError: Boolean = false,
)

/** Last persisted test outcome. Only ever written from a real [ConnectionTestResult]. */
data class StoredTestResult(val success: Boolean, val message: String, val checkedAt: Long, val networkError: Boolean = false)

data class IntegrationHealth(
    val type: IntegrationType,
    val state: ConnectionState,
    val message: String?,
    val lastCheckedAt: Long?,
    val missingItems: List<String>,
    val networkError: Boolean = false,
) {
    val isConnected: Boolean get() = state == ConnectionState.CONNECTED
}
