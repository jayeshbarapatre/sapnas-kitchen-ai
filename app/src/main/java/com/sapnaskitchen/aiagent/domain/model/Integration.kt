package com.sapnaskitchen.aiagent.domain.model

import kotlinx.serialization.Serializable

enum class IntegrationType(val displayName: String, val shortDescription: String) {
    GEMINI("Google Gemini", "AI order understanding · free tier"),
    OPENAI("OpenAI", "AI order understanding · paid"),
    MAPS("Google Maps / Geocoding", "Customer locations and distance checks"),
    WHATSAPP("WhatsApp", "Customer conversations"),
    PORTER("Porter", "Delivery booking"),
    BACKEND("Cloud Backend", "24/7 Webhook & Auto-Sync Server"),
}

/** Secrets stored only in the Keystore-protected credential vault. */
enum class CredentialKey {
    OPENAI_API_KEY,
    GEMINI_API_KEY,
    MAPS_API_KEY,
    WHATSAPP_ACCESS_TOKEN,
    PORTER_API_KEY,
    BACKEND_API_TOKEN,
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
    val backendBaseUrl: String = "",
    /** Chat model used for message understanding. Editable by the owner. */
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    /** Which provider the AI gateway uses. Never switched automatically. */
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    /** App-side cost guards, enforced before any request leaves the phone. */
    val aiDailyRequestLimit: Int = DEFAULT_DAILY_LIMIT,
    val aiPerMinuteLimit: Int = DEFAULT_PER_MINUTE_LIMIT,
    val aiMaxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
) {
    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash-lite"
        const val DEFAULT_DAILY_LIMIT = 200
        const val DEFAULT_PER_MINUTE_LIMIT = 8
        const val DEFAULT_MAX_OUTPUT_TOKENS = 300
        /** Models Google lists as "Free of charge" on the free tier (checked 2026-12-14). Availability per key is verified by the connection test. */
        val GEMINI_FREE_TIER_MODELS = listOf("gemini-2.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-3.8-flash")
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

/**
 * AI providers the gateway can route to. Adding one = new enum entry + a [com.sapnaskitchen.aiagent.ai.LanguageModel]
 * adapter + a connection tester. [available] = false entries are shown as "planned" and can't be selected.
 */
@Serializable
enum class AiProvider(val label: String, val integration: IntegrationType?, val pricing: String, val available: Boolean) {
    GEMINI("Google Gemini", IntegrationType.GEMINI, "Free tier on eligible Flash / Flash-Lite models. Paid only if you enable billing on your Google project.", true),
    OPENAI("OpenAI", IntegrationType.OPENAI, "Paid per token. No free tier.", true),
    GROK("xAI Grok", null, "Paid per token. No standing free tier (only one-time sign-up credits). Not built yet.", false),
}
