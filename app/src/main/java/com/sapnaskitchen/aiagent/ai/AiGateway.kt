package com.sapnaskitchen.aiagent.ai

import android.content.Context
import com.sapnaskitchen.aiagent.automation.Notifications
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AiProvider
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

// =====================================================================================================================
// AI gateway: the single entry point for every AI call. It owns cost control and failure policy so adapters stay dumb.
//
//  * One attempt per message. No automatic retries, ever.
//  * Never switches to another provider. The owner's selection is the only provider used.
//  * App-side caps (per minute, per day, output tokens) are checked before a request leaves the phone.
//  * Quota exhausted / key rejected → AI is paused (same as the owner's "Pause All AI"), the owner is notified,
//    and the event is audited. Deterministic menu, order and automation code keeps running; chats fall to the owner.
//  * Dishes the model names that are not on the menu are dropped here, whatever the provider said.
// =====================================================================================================================

enum class AiErrorKind(val label: String) {
    QUOTA_EXHAUSTED("Quota exhausted"),
    RATE_LIMITED("Rate limited"),
    APP_LIMIT("App limit reached"),
    INVALID_KEY("Key rejected"),
    NETWORK("Network failure"),
    PROVIDER_UNAVAILABLE("Provider unavailable"),
    BAD_OUTPUT("Unusable answer"),
    NOT_CONFIGURED("Not configured"),
    OTHER("Error"),
}

@Serializable
data class AiErrorEntry(val at: Long, val provider: String, val kind: AiErrorKind, val message: String)

@Serializable
data class AiUsage(
    val day: String = "",
    val requestsToday: Int = 0,
    val tokensToday: Long = 0,
    val failuresToday: Int = 0,
    val minuteWindowStart: Long = 0,
    val minuteCount: Int = 0,
    val cooldownUntil: Long = 0,
    /** Day on which the provider reported its quota exhausted; AI calls are refused for the rest of that day. */
    val quotaExhaustedDay: String? = null,
    val lastSuccessAt: Long? = null,
    val errors: List<AiErrorEntry> = emptyList(),
) {
    fun rolledTo(today: String) = if (day == today) this else copy(day = today, requestsToday = 0, tokensToday = 0, failuresToday = 0)
    fun withError(e: AiErrorEntry) = copy(failuresToday = failuresToday + 1, errors = (listOf(e) + errors).take(MAX_ERRORS))

    companion object { const val MAX_ERRORS = 30 }
}

/** Persists usage counters and the error log (non-secret; never contains keys or customer data). */
interface AiUsageStore {
    val usage: StateFlow<AiUsage>
    suspend fun update(transform: (AiUsage) -> AiUsage)
}

/** Owner alerts. Separate interface so the gateway is unit-testable. */
fun interface AiAlerts {
    fun notifyOwner(title: String, text: String)
}

@Singleton
class AiGateway @Inject constructor(
    private val settings: SettingsRepository,
    private val gemini: GeminiLanguageModel,
    private val openAi: OpenAiLanguageModel,
    private val usageStore: AiUsageStore,
    private val alerts: AiAlerts,
    private val audit: AuditRepository,
    private val clock: Clock,
) : LanguageModel {
    override val name = "AI gateway"
    private val lock = Mutex()

    override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession): ModelResult {
        val config = settings.integrationConfig.first()
        val provider = config.aiProvider
        val model: LanguageModel = when (provider) {
            AiProvider.GEMINI -> gemini
            AiProvider.OPENAI -> openAi
            AiProvider.GROK -> return fail(provider, AiErrorKind.NOT_CONFIGURED, "${provider.label} is not available in this version.")
        }
        val now = clock.now()
        val today = dayKey(now)

        // ---- Guards (no network) -----------------------------------------------------------------------------------
        val guard: Pair<AiErrorKind, String>? = lock.withLock {
            val u = usageStore.usage.value.rolledTo(today)
            when {
                u.quotaExhaustedDay == today ->
                    AiErrorKind.QUOTA_EXHAUSTED to "${provider.label} quota is exhausted for today. AI is paused; chats are left for you."
                now < u.cooldownUntil -> AiErrorKind.RATE_LIMITED to "${provider.label} asked us to slow down. Try again in a minute."
                u.requestsToday >= config.aiDailyRequestLimit ->
                    AiErrorKind.APP_LIMIT to "Daily AI limit of ${config.aiDailyRequestLimit} requests reached (your app setting)."
                now - u.minuteWindowStart < 60_000 && u.minuteCount >= config.aiPerMinuteLimit ->
                    AiErrorKind.APP_LIMIT to "Per-minute AI limit of ${config.aiPerMinuteLimit} reached. The next message will be handled shortly."
                else -> {
                    val fresh = now - u.minuteWindowStart >= 60_000
                    usageStore.update {
                        it.rolledTo(today).copy(
                            requestsToday = u.requestsToday + 1,
                            minuteWindowStart = if (fresh) now else u.minuteWindowStart,
                            minuteCount = if (fresh) 1 else u.minuteCount + 1,
                        )
                    }
                    null
                }
            }
        }
        if (guard != null) {
            val (kind, msg) = guard
            if (kind == AiErrorKind.APP_LIMIT && msg.startsWith("Daily")) pauseAndNotify(provider, "AI daily limit reached", msg)
            return fail(provider, kind, msg, record = kind != AiErrorKind.QUOTA_EXHAUSTED)
        }

        // ---- One attempt -------------------------------------------------------------------------------------------
        return when (val r = model.understand(message, menu, session)) {
            is ModelResult.Understood -> {
                usageStore.update { it.rolledTo(today).copy(tokensToday = it.tokensToday + r.tokensUsed, lastSuccessAt = now) }
                r.copy(understanding = keepOnlyMenuItems(r.understanding, menu))
            }
            is ModelResult.Failed -> {
                if (r.tokensUsed > 0) usageStore.update { it.rolledTo(today).copy(tokensToday = it.tokensToday + r.tokensUsed) }
                val kind = classify(r)
                when (kind) {
                    AiErrorKind.QUOTA_EXHAUSTED -> {
                        usageStore.update { it.copy(quotaExhaustedDay = today) }
                        pauseAndNotify(provider, "${provider.label} free quota exhausted",
                            "AI replies are paused. Orders, menu and kitchen workflows continue; reply to customers yourself. " +
                                "No paid provider was used.")
                    }
                    AiErrorKind.RATE_LIMITED -> usageStore.update { it.copy(cooldownUntil = now + 60_000) }
                    AiErrorKind.INVALID_KEY -> pauseAndNotify(provider, "${provider.label} rejected the API key",
                        "AI replies are paused. Check the key in AI provider settings.")
                    else -> Unit
                }
                fail(provider, kind, r.message).let { r }
            }
        }
    }

    /** Owner action after fixing the cause (new key, billing decision, next day). Does not resume AI by itself. */
    suspend fun clearQuotaBlock() {
        usageStore.update { it.copy(quotaExhaustedDay = null, cooldownUntil = 0) }
        audit.log(AuditCategory.AI, "AI quota block cleared", "Cleared by owner")
    }

    private suspend fun fail(provider: AiProvider, kind: AiErrorKind, message: String, record: Boolean = true): ModelResult.Failed {
        if (record) {
            val today = dayKey(clock.now())
            usageStore.update { it.rolledTo(today).withError(AiErrorEntry(clock.now(), provider.label, kind, message.take(300))) }
        }
        return ModelResult.Failed(message, networkError = kind == AiErrorKind.NETWORK)
    }

    private suspend fun pauseAndNotify(provider: AiProvider, title: String, text: String) {
        settings.update { if (it.aiStatus == AiStatus.ACTIVE) it.copy(aiStatus = AiStatus.PAUSED) else it }
        audit.log(AuditCategory.AI, title, "${provider.label}: AI paused automatically")
        alerts.notifyOwner(title, text)
    }

    companion object {
        fun dayKey(epochMs: Long): String = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()

        fun classify(r: ModelResult.Failed): AiErrorKind {
            val m = r.message.lowercase()
            return when {
                r.networkError -> AiErrorKind.NETWORK
                r.httpCode == 429 && "perday" !in m && ("per minute" in m || "perminute" in m || "rate limit" in m) -> AiErrorKind.RATE_LIMITED
                r.httpCode == 429 || r.providerStatus == "RESOURCE_EXHAUSTED" -> AiErrorKind.QUOTA_EXHAUSTED
                r.httpCode == 401 || r.httpCode == 403 -> AiErrorKind.INVALID_KEY
                r.httpCode == 400 && ("api key" in m || "api_key" in m) -> AiErrorKind.INVALID_KEY
                r.httpCode != null && r.httpCode >= 500 -> AiErrorKind.PROVIDER_UNAVAILABLE
                "no " in m && "key saved" in m -> AiErrorKind.NOT_CONFIGURED
                "format" in m || "cut off" in m || "empty" in m || "unreadable" in m || "blocked" in m -> AiErrorKind.BAD_OUTPUT
                else -> AiErrorKind.OTHER
            }
        }

        /** Drops any dish the model named that is not an active menu item (case-insensitive exact name). */
        fun keepOnlyMenuItems(u: AiUnderstanding, menu: List<MenuItem>): AiUnderstanding {
            val names = menu.filter { !it.isArchived }.associateBy { it.name.trim().lowercase() }
            val kept = u.items.mapNotNull { i -> names[i.name.trim().lowercase()]?.let { ExtractedItem(it.name, i.quantity.coerceIn(1, 50)) } }
            return u.copy(items = kept)
        }
    }
}

// ------------------------------------------------------------------ Android implementations

@Singleton
class PrefsAiUsageStore @Inject constructor(@ApplicationContext context: Context) : AiUsageStore {
    private val prefs = context.getSharedPreferences("ai_usage", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow(
        prefs.getString(KEY, null)?.let { runCatching { json.decodeFromString(AiUsage.serializer(), it) }.getOrNull() } ?: AiUsage(),
    )
    override val usage: StateFlow<AiUsage> = state.asStateFlow()
    private val mutex = Mutex()

    override suspend fun update(transform: (AiUsage) -> AiUsage) = mutex.withLock {
        val next = transform(state.value)
        state.value = next
        prefs.edit().putString(KEY, json.encodeToString(AiUsage.serializer(), next)).apply()
    }

    private companion object { const val KEY = "usage_v1" }
}

class NotificationAiAlerts @Inject constructor(@ApplicationContext private val context: Context) : AiAlerts {
    override fun notifyOwner(title: String, text: String) {
        Notifications.post(context, 4_201, Notifications.CHANNEL_ALERTS, title, text)
    }
}
