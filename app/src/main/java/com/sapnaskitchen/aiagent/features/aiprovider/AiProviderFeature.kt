package com.sapnaskitchen.aiagent.features.aiprovider

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.ai.AiGateway
import com.sapnaskitchen.aiagent.ai.AiUsage
import com.sapnaskitchen.aiagent.ai.AiUsageStore
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.RankBar
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SettingsRow
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkChip
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AiProvider
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.ManageCredentialsUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AiProviderUi(val settings: OwnerSettings, val config: IntegrationConfig, val health: List<IntegrationHealth>, val usage: AiUsage, val today: String)

@HiltViewModel
class AiProviderViewModel @Inject constructor(
    private val settings: SettingsRepository,
    observeHealth: ObserveIntegrationHealthUseCase,
    private val usageStore: AiUsageStore,
    private val gateway: AiGateway,
    private val manage: ManageCredentialsUseCase,
    private val ownerControl: OwnerControlUseCase,
    private val audit: AuditRepository,
    private val clock: Clock,
) : ViewModel() {
    val state = combine(settings.settings, settings.integrationConfig, observeHealth(), usageStore.usage) { s, c, h, u ->
        AiProviderUi(s, c, h, u, AiGateway.dayKey(clock.now()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _blocked = MutableStateFlow<ActionResult.Blocked?>(null)
    val blocked = _blocked.asStateFlow()

    /** Switching provider pauses AI: the new provider has not been verified for live chats yet. Never automatic. */
    fun selectProvider(p: AiProvider) = viewModelScope.launch {
        if (!p.available) { _messages.send("${p.label} is not available in this version."); return@launch }
        settings.update { if (it.aiStatus == AiStatus.ACTIVE) it.copy(aiStatus = AiStatus.PAUSED) else it }
        settings.updateIntegrationConfig { it.copy(aiProvider = p) }
        audit.log(AuditCategory.AI, "AI provider set to ${p.label}", "Selected by owner; AI paused until resumed")
        _messages.send("${p.label} selected. AI is paused until you resume it.")
    }

    fun selectGeminiModel(model: String) = viewModelScope.launch {
        manage.updateConfig(IntegrationType.GEMINI) { it.copy(geminiModel = model) }
        _messages.send("Model set to $model. Run the connection test again.")
    }

    fun saveLimits(daily: Int, perMinute: Int, maxTokens: Int) = viewModelScope.launch {
        settings.updateIntegrationConfig {
            it.copy(aiDailyRequestLimit = daily.coerceIn(1, 5_000), aiPerMinuteLimit = perMinute.coerceIn(1, 60), aiMaxOutputTokens = maxTokens.coerceIn(64, 1_024))
        }
        audit.log(AuditCategory.AI, "AI limits updated", "daily=$daily, perMinute=$perMinute, maxOutputTokens=$maxTokens")
        _messages.send("Limits saved")
    }

    fun setAi(on: Boolean) = viewModelScope.launch {
        when (val r = ownerControl.setAiStatus(if (on) AiStatus.ACTIVE else AiStatus.PAUSED)) {
            ActionResult.Success -> _messages.send(if (on) "AI resumed" else "All AI paused")
            is ActionResult.Blocked -> _blocked.value = r
        }
    }

    fun clearQuota() = viewModelScope.launch { gateway.clearQuotaBlock(); _messages.send("Quota block cleared. AI stays paused until you resume it.") }
    fun dismissBlocked() { _blocked.value = null }
}

@Composable
fun AiProviderScreen(onBack: () -> Unit, onOpenIntegration: (IntegrationType) -> Unit, onAiTest: () -> Unit, vm: AiProviderViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    SkScreen(title = "AI provider", subtitle = "Model, key, limits and usage", onBack = onBack, messages = vm.messages) { padding ->
        val s = state ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        val cfg = s.config
        val providerHealth = cfg.aiProvider.integration?.let { t -> s.health.firstOrNull { it.type == t } }
        val u = s.usage.rolledTo(s.today)
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.xxxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (u.quotaExhaustedDay == s.today) item {
                InfoBanner("${cfg.aiProvider.label} quota is exhausted for today. AI is paused and chats are left for you. No paid provider was used.",
                    StatusTone.Danger, actionLabel = "Clear", onAction = vm::clearQuota)
            }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    ToggleRow("AI replies", s.settings.aiStatus == AiStatus.ACTIVE, vm::setAi,
                        subtitle = "Turning on needs a passed connection test. Same switch as “Pause All AI”.", icon = SkIcons.Sparkle)
                }
            }
            item { SectionHeader("Provider") }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    AiProvider.entries.forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = cfg.aiProvider == p, onClick = { vm.selectProvider(p) }, enabled = p.available)
                            Column(Modifier.weight(1f).padding(start = Spacing.sm)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.label, style = MaterialTheme.typography.titleSmall)
                                    Spacer(Modifier.padding(start = Spacing.sm))
                                    when {
                                        !p.available -> StatusPill("Planned", StatusTone.Neutral)
                                        p == AiProvider.GEMINI -> StatusPill("Free tier", StatusTone.Success)
                                        else -> StatusPill("Paid", StatusTone.Warning)
                                    }
                                }
                                Text(p.pricing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item {
                Text("The app never switches provider by itself and never turns on billing. Paid usage only happens if you select a paid provider, " +
                    "or enable billing on your own Google project.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (cfg.aiProvider == AiProvider.GEMINI) {
                item { SectionHeader("Gemini model") }
                item {
                    SkCard {
                        Text("Free-tier models (Google pricing page, checked 14 Dec 2026). The connection test confirms your key can use the one you pick.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(Spacing.sm))
                        IntegrationConfig.GEMINI_FREE_TIER_MODELS.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(vertical = 2.dp)) {
                                row.forEach { m -> SkChip(m, cfg.geminiModel == m) { vm.selectGeminiModel(m) } }
                            }
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        Text("Recommended: gemini-2.5-flash-lite (lowest paid price if billing is ever enabled; enough for intent extraction).",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { SectionHeader("API key & connection") }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    val type = cfg.aiProvider.integration
                    if (type != null) SettingsRow(
                        "${cfg.aiProvider.label} key and test",
                        subtitle = providerHealth?.let { it.message ?: it.state.label } ?: "Not configured",
                        icon = Icons.Default.Key,
                        trailing = { providerHealth?.let { StatusPill(it.state.label, it.state.tone()) } },
                        onClick = { onOpenIntegration(type) },
                    )
                    SettingsRow("Try it in AI test chat", subtitle = "Hindi, Gujarati, English — nothing is sent to customers", icon = SkIcons.Inbox, onClick = onAiTest)
                }
            }
            item { SectionHeader("Usage today") }
            item {
                SkCard {
                    KeyValueRow("Requests", "${u.requestsToday} / ${cfg.aiDailyRequestLimit}", emphasize = true)
                    RankBar("Daily limit used", "${(u.requestsToday * 100 / cfg.aiDailyRequestLimit.coerceAtLeast(1))}%",
                        u.requestsToday.toFloat() / cfg.aiDailyRequestLimit.coerceAtLeast(1))
                    KeyValueRow("Tokens (reported by provider)", u.tokensToday.toString())
                    KeyValueRow("Failures", u.failuresToday.toString())
                    KeyValueRow("Last success", u.lastSuccessAt?.let(::formatRelative) ?: "—")
                    Text("Counted on this phone. Google’s own free-tier limits are shown in AI Studio → Rate limits.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SectionHeader("Cost guards") }
            item { LimitsCard(cfg, vm::saveLimits) }
            item { SectionHeader("Error log") }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.md)) {
                    if (s.usage.errors.isEmpty()) Text("No AI errors recorded.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Spacing.sm))
                    s.usage.errors.forEach { e ->
                        Column(Modifier.fillMaxWidth().padding(Spacing.sm)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(e.kind.label, if (e.kind.name.startsWith("QUOTA") || e.kind.name == "INVALID_KEY") StatusTone.Danger else StatusTone.Warning)
                                Spacer(Modifier.padding(start = Spacing.sm))
                                Text("${e.provider} · ${formatDateTime(e.at)}", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(e.message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    blocked?.let { b ->
        AlertDialog(onDismissRequest = vm::dismissBlocked, title = { Text("AI can’t be turned on yet") },
            text = { Text(b.reasons.joinToString("\n") { "• $it" }) },
            confirmButton = { TextButton(onClick = vm::dismissBlocked) { Text("OK") } })
    }
}


@Composable
private fun LimitsCard(cfg: IntegrationConfig, onSave: (Int, Int, Int) -> Unit) {
    var daily by rememberSaveable(cfg.aiDailyRequestLimit) { mutableStateOf(cfg.aiDailyRequestLimit.toString()) }
    var perMin by rememberSaveable(cfg.aiPerMinuteLimit) { mutableStateOf(cfg.aiPerMinuteLimit.toString()) }
    var tokens by rememberSaveable(cfg.aiMaxOutputTokens) { mutableStateOf(cfg.aiMaxOutputTokens.toString()) }
    SkCard {
        Text("Checked on the phone before any request is sent. Reaching the daily limit pauses AI and notifies you.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SkTextField(daily, { daily = it.filter(Char::isDigit) }, "Max AI requests per day", keyboardType = KeyboardType.Number)
        SkTextField(perMin, { perMin = it.filter(Char::isDigit) }, "Max AI requests per minute", keyboardType = KeyboardType.Number)
        SkTextField(tokens, { tokens = it.filter(Char::isDigit) }, "Max output tokens per answer", keyboardType = KeyboardType.Number,
            supporting = "64–1024. Answers are small JSON objects; 300 is plenty.")
        Spacer(Modifier.height(Spacing.sm))
        PrimaryButton("Save limits", {
            onSave(daily.toIntOrNull() ?: cfg.aiDailyRequestLimit, perMin.toIntOrNull() ?: cfg.aiPerMinuteLimit, tokens.toIntOrNull() ?: cfg.aiMaxOutputTokens)
        }, Modifier.fillMaxWidth())
    }
}
