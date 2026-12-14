package com.sapnaskitchen.aiagent.domain.usecase

import com.sapnaskitchen.aiagent.domain.model.AiProvider
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Pure guard rules, kept separate so they can be unit-tested without Android. */
object OwnerControlRules {

    fun canSetKitchen(target: KitchenStatus, settings: OwnerSettings): ActionResult = when {
        target == KitchenStatus.NEEDS_OWNER_SETUP -> ActionResult.Blocked("Setup status cannot be selected manually.")
        !settings.setupCompleted -> ActionResult.Blocked("Complete the initial setup before opening or closing the kitchen.")
        else -> ActionResult.Success
    }

    fun canSetAi(target: AiStatus, settings: OwnerSettings, health: List<IntegrationHealth>, provider: AiProvider = AiProvider.GEMINI): ActionResult {
        if (target == AiStatus.PAUSED) return ActionResult.Success
        val reasons = buildList {
            if (!settings.setupCompleted) add("Complete the initial setup.")
            val type = provider.integration
            if (type == null) add("${provider.label} is not available yet. Choose another AI provider.")
            else if (health.stateOf(type) != ConnectionState.CONNECTED)
                add("${provider.label} must pass a connection test.")
            if (health.stateOf(IntegrationType.WHATSAPP) != ConnectionState.CONNECTED)
                add("WhatsApp must pass a connection test.")
        }
        return if (reasons.isEmpty()) ActionResult.Success else ActionResult.Blocked(reasons)
    }

    fun canSetPorterAutomation(enable: Boolean, settings: OwnerSettings, health: List<IntegrationHealth>): ActionResult {
        if (!enable) return ActionResult.Success
        val reasons = buildList {
            if (!settings.setupCompleted) add("Complete the initial setup.")
            if (!settings.hasPickupCoordinates) add("Add pickup coordinates in Business profile.")
            if (health.stateOf(IntegrationType.PORTER) != ConnectionState.CONNECTED)
                add("Porter must pass a connection test.")
        }
        return if (reasons.isEmpty()) ActionResult.Success else ActionResult.Blocked(reasons)
    }

    /** Applies setup completion without ever opening the kitchen or enabling automation. */
    fun completeSetup(form: OwnerSettings, current: OwnerSettings): OwnerSettings = form.copy(
        setupCompleted = true,
        setupDeferred = false,
        kitchenStatus = if (current.kitchenStatus == KitchenStatus.NEEDS_OWNER_SETUP) KitchenStatus.CLOSED else current.kitchenStatus,
        aiStatus = current.aiStatus,
        porterAutomationEnabled = current.porterAutomationEnabled,
        themeMode = current.themeMode,
        healthChecksEnabled = current.healthChecksEnabled,
    )

    fun validateSetup(settings: OwnerSettings): ActionResult {
        val reasons = buildList {
            if (settings.businessAddress.isBlank()) add("Business address is required.")
            if (settings.effectivePickupAddress.isBlank()) add("Porter pickup address is required.")
            if (settings.businessWhatsAppNumber.isBlank()) add("Business WhatsApp number is required.")
        }
        return if (reasons.isEmpty()) ActionResult.Success else ActionResult.Blocked(reasons)
    }

    /** The global AI pause overrides every per-conversation switch. */
    fun isAiAllowedFor(conversationAiEnabled: Boolean, settings: OwnerSettings): Boolean =
        settings.aiStatus == AiStatus.ACTIVE && conversationAiEnabled

    /** What the dashboard should show for the AI agent. */
    fun aiDisplayState(settings: OwnerSettings, health: List<IntegrationHealth>, provider: AiProvider = AiProvider.GEMINI): AiDisplayState {
        if (settings.aiStatus == AiStatus.ACTIVE) return AiDisplayState.ACTIVE
        val configured = listOfNotNull(provider.integration, IntegrationType.WHATSAPP).size == 2 && listOfNotNull(provider.integration, IntegrationType.WHATSAPP).all {
            health.stateOf(it) != ConnectionState.NOT_CONFIGURED
        }
        return if (configured) AiDisplayState.PAUSED else AiDisplayState.NOT_CONFIGURED
    }

    private fun List<IntegrationHealth>.stateOf(type: IntegrationType) =
        firstOrNull { it.type == type }?.state ?: ConnectionState.NOT_CONFIGURED
}

enum class AiDisplayState(val label: String) { ACTIVE("AI ACTIVE"), PAUSED("AI PAUSED"), NOT_CONFIGURED("NOT CONFIGURED") }

class OwnerControlUseCase @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val observeHealth: ObserveIntegrationHealthUseCase,
    private val audit: AuditRepository,
    private val events: com.sapnaskitchen.aiagent.domain.repository.EventRepository,
) {
    suspend fun setKitchenStatus(target: KitchenStatus): ActionResult {
        val settings = settingsRepository.settings.first()
        val result = OwnerControlRules.canSetKitchen(target, settings)
        if (result is ActionResult.Success) {
            settingsRepository.update { it.copy(kitchenStatus = target) }
            audit.log(AuditCategory.KITCHEN, "Kitchen ${target.label.uppercase()}", "Changed by owner")
            if (target == KitchenStatus.OPEN || target == KitchenStatus.CLOSED) {
                events.logKitchenEvent(
                    if (target == KitchenStatus.OPEN) com.sapnaskitchen.aiagent.domain.model.KitchenEventType.OPENED
                    else com.sapnaskitchen.aiagent.domain.model.KitchenEventType.CLOSED,
                    source = "OWNER", details = "Changed by owner",
                )
            }
        }
        return result
    }

    suspend fun setAiStatus(target: AiStatus): ActionResult {
        val settings = settingsRepository.settings.first()
        val provider = settingsRepository.integrationConfig.first().aiProvider
        val result = OwnerControlRules.canSetAi(target, settings, observeHealth().first(), provider)
        if (result is ActionResult.Success) {
            settingsRepository.update { it.copy(aiStatus = target) }
            audit.log(AuditCategory.SETTINGS, "AI ${target.label.uppercase()}", "Changed by owner")
        }
        return result
    }

    suspend fun setPorterAutomation(enable: Boolean): ActionResult {
        val settings = settingsRepository.settings.first()
        val result = OwnerControlRules.canSetPorterAutomation(enable, settings, observeHealth().first())
        if (result is ActionResult.Success) {
            settingsRepository.update { it.copy(porterAutomationEnabled = enable) }
            audit.log(AuditCategory.DELIVERY, "Porter automation ${if (enable) "ON" else "OFF"}", "Changed by owner")
        }
        return result
    }

    suspend fun completeSetup(form: OwnerSettings): ActionResult {
        val valid = OwnerControlRules.validateSetup(form)
        if (valid !is ActionResult.Success) return valid
        settingsRepository.update { current -> OwnerControlRules.completeSetup(form, current) }
        audit.log(AuditCategory.SETTINGS, "Initial setup completed", "Kitchen CLOSED, AI PAUSED, Porter automation OFF")
        return ActionResult.Success
    }

    suspend fun deferSetup() {
        settingsRepository.update { it.copy(setupDeferred = true) }
    }

    suspend fun saveOwnerSettings(form: OwnerSettings): ActionResult {
        val current = settingsRepository.settings.first()
        if (current.setupCompleted) {
            val valid = OwnerControlRules.validateSetup(form)
            if (valid !is ActionResult.Success) return valid
        }
        settingsRepository.update {
            form.copy(
                setupCompleted = it.setupCompleted,
                setupDeferred = it.setupDeferred,
                kitchenStatus = it.kitchenStatus,
                aiStatus = it.aiStatus,
                porterAutomationEnabled = if (form.hasPickupCoordinates) it.porterAutomationEnabled else false,
                themeMode = it.themeMode,
                healthChecksEnabled = it.healthChecksEnabled,
            )
        }
        audit.log(AuditCategory.SETTINGS, "Business profile updated")
        return ActionResult.Success
    }
}
