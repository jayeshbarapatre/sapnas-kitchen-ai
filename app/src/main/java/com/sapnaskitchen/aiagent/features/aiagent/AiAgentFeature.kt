package com.sapnaskitchen.aiagent.features.aiagent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.coreui.components.AnimatedNumber
import com.sapnaskitchen.aiagent.coreui.components.HeroCard
import com.sapnaskitchen.aiagent.coreui.components.KpiCard
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SettingsRow
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AutomationEvent
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.ChatAttention
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.AiDisplayState
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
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

/** Read-only view of the AI agent assembled from existing data. The only actions are the existing pause / resume controls. */
data class AiAgentUiState(
    val settings: OwnerSettings,
    val health: List<IntegrationHealth>,
    val conversations: List<Conversation>,
    val attention: ChatAttention,
    val events: List<AutomationEvent>,
    val aiOrders: List<Order>,
    val provider: com.sapnaskitchen.aiagent.domain.model.AiProvider = com.sapnaskitchen.aiagent.domain.model.AiProvider.GEMINI,
) {
    val display: AiDisplayState get() = OwnerControlRules.aiDisplayState(settings, health, provider)
    val aiEnabledChats: Int get() = conversations.count { it.aiEnabled && !it.manualTakeover }
}

@HiltViewModel
class AiAgentViewModel @Inject constructor(
    settings: SettingsRepository,
    observeHealth: ObserveIntegrationHealthUseCase,
    conversations: ConversationRepository,
    events: EventRepository,
    orders: OrderRepository,
    private val ownerControl: OwnerControlUseCase,
) : ViewModel() {
    val state = combine(
        combine(settings.settings, settings.integrationConfig) { s, c -> s to c }, observeHealth(), conversations.observeConversations(), conversations.observeAttention(),
        combine(events.observeAutomationEvents(20), orders.observeOrders()) { e, o -> e to o.filter { it.source == OrderSource.WHATSAPP } },
    ) { (s, cfg), h, c, a, (e, o) -> AiAgentUiState(s, h, c, a, e, o, cfg.aiProvider) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _blocked = MutableStateFlow<ActionResult.Blocked?>(null)
    val blocked = _blocked.asStateFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setAi(target: AiStatus) = viewModelScope.launch {
        when (val r = ownerControl.setAiStatus(target)) {
            ActionResult.Success -> _messages.send(if (target == AiStatus.ACTIVE) "AI resumed" else "All AI paused")
            is ActionResult.Blocked -> _blocked.value = r
        }
    }
    fun dismissBlocked() { _blocked.value = null }
}

@Composable
fun AiAgentScreen(
    onBack: () -> Unit,
    onInbox: () -> Unit,
    onAutomation: () -> Unit,
    onAiTest: () -> Unit,
    onApiConfig: () -> Unit,
    vm: AiAgentViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    var confirmPause by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    SkScreen(title = "AI Agent", subtitle = "Control centre", onBack = onBack, messages = vm.messages) { padding ->
        val s = state ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        val b = SkBrand.tokens
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.xxxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                HeroCard(brush = if (s.display == AiDisplayState.ACTIVE) b.hero else b.warm) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(b.heroOn.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Icon(SkIcons.Sparkle, null, tint = b.heroOn, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(Spacing.md))
                        Column {
                            Text("AI ORDER ASSISTANT", style = MaterialTheme.typography.labelMedium, color = b.heroMuted)
                            Text(s.display.label, style = MaterialTheme.typography.headlineMedium, color = b.heroOn)
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        when (s.display) {
                            AiDisplayState.ACTIVE -> "Authorised. The global pause overrides every chat. The automatic reply engine is not installed in this version, so nothing is sent to customers automatically."
                            AiDisplayState.PAUSED -> "AI will not reply to anyone. Resuming needs ${s.provider.label} and WhatsApp to pass a real connection test."
                            AiDisplayState.NOT_CONFIGURED -> "Add and verify your AI provider (${s.provider.label}) and WhatsApp before AI can be resumed."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = b.heroMuted,
                    )
                    Spacer(Modifier.height(Spacing.lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        when (s.display) {
                            AiDisplayState.ACTIVE -> HeroAction("Pause All AI", Modifier.weight(1f)) { confirmPause = true }
                            AiDisplayState.PAUSED -> HeroAction("Resume AI", Modifier.weight(1f)) { vm.setAi(AiStatus.ACTIVE) }
                            AiDisplayState.NOT_CONFIGURED -> HeroAction("Configure", Modifier.weight(1f), onApiConfig)
                        }
                    }
                }
            }
            item { SectionHeader("Conversations") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        KpiCard("Chats", s.conversations.size.toLong(), { it.toString() }, SkIcons.Inbox, Modifier.weight(1f), onClick = onInbox)
                        KpiCard("AI allowed", s.aiEnabledChats.toLong(), { it.toString() }, SkIcons.Sparkle, Modifier.weight(1f), onClick = onInbox)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        KpiCard("Waiting for you", s.attention.takenOver.toLong(), { it.toString() }, SkIcons.Chef, Modifier.weight(1f),
                            accent = if (s.attention.takenOver > 0) SkBrand.status.onWarningContainer else MaterialTheme.colorScheme.primary, onClick = onInbox)
                        KpiCard("Unsent drafts", s.attention.drafts.toLong(), { it.toString() }, SkIcons.Receipt, Modifier.weight(1f), onClick = onInbox)
                    }
                }
            }
            item { SectionHeader("WhatsApp orders") }
            item {
                SkCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Orders created from WhatsApp", style = MaterialTheme.typography.titleSmall)
                            Text("All time · stored on this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AnimatedNumber(s.aiOrders.size.toLong(), { it.toString() }, MaterialTheme.typography.headlineMedium)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        StatusPill(if (s.settings.whatsAppCaptureEnabled) "Message capture on" else "Message capture off",
                            if (s.settings.whatsAppCaptureEnabled) StatusTone.Success else StatusTone.Neutral)
                        StatusPill(if (s.settings.kitchenCommandsEnabled) "READY commands on" else "READY commands off",
                            if (s.settings.kitchenCommandsEnabled) StatusTone.Success else StatusTone.Neutral)
                    }
                }
            }
            item { SectionHeader("Recent automation") }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.md)) {
                    if (s.events.isEmpty()) {
                        Text("No automated events yet. Captured messages and kitchen READY commands are listed here.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Spacing.sm))
                    } else s.events.take(8).forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            Spacer(Modifier.width(Spacing.md))
                            Column(Modifier.weight(1f)) {
                                Text(e.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${e.type} · ${e.status.name.lowercase().replace('_', ' ')} · ${formatRelative(e.at)}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item { SectionHeader("Tools") }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    SettingsRow("Open inbox", subtitle = "WhatsApp-style view of customer chats", icon = SkIcons.Inbox, onClick = onInbox)
                    SettingsRow("AI test chat", subtitle = "Try the AI safely — nothing is sent", icon = Icons.Default.Science, onClick = onAiTest)
                    SettingsRow("WhatsApp automation", subtitle = "Message capture, READY commands, AI model", icon = SkIcons.Gear, onClick = onAutomation)
                    SettingsRow("AI provider", subtitle = "Model, key, limits, usage and errors", icon = Icons.Default.Key, onClick = onApiConfig)
                }
            }
        }
    }
    if (confirmPause) ConfirmDialog("Pause all AI?", "AI stops replying in every chat until you resume it.", "Pause AI",
        { vm.setAi(AiStatus.PAUSED) }, { confirmPause = false }, destructive = true)
    blocked?.let { bl ->
        AlertDialog(onDismissRequest = vm::dismissBlocked, title = { Text("Not available yet") },
            text = { Text(bl.reasons.joinToString("\n") { "• $it" }) },
            confirmButton = { TextButton(onClick = vm::dismissBlocked) { Text("OK") } })
    }
}

@Composable
private fun HeroAction(text: String, modifier: Modifier, onClick: () -> Unit) {
    val b = SkBrand.tokens
    Box(
        modifier.height(52.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(b.heroOn)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
}
