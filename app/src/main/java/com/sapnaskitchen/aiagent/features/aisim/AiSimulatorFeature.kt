package com.sapnaskitchen.aiagent.features.aisim

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.ai.AgentBrain
import com.sapnaskitchen.aiagent.ai.AgentEffect
import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.LanguageModel
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.SimulatedLanguageModel
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SimSpeaker { CUSTOMER, AGENT, SYSTEM }
data class SimLine(val speaker: SimSpeaker, val text: String)

data class SimState(
    val lines: List<SimLine> = emptyList(),
    val session: AgentSession = AgentSession(),
    val useOpenAi: Boolean = false,
    val busy: Boolean = false,
)

/**
 * Test the agent safely: nothing is sent to WhatsApp and no order is saved. Uses the real local menu and settings.
 * With "Live AI" selected the real provider chosen in AI provider settings is called through the [AiGateway]
 * (same limits and quota handling as live chats; needs a saved key). Failures are shown, never replaced by fake replies.
 */
@HiltViewModel
class AiSimulatorViewModel @Inject constructor(
    private val simulated: SimulatedLanguageModel,
    private val openAi: com.sapnaskitchen.aiagent.ai.AiGateway,
    private val menu: MenuRepository,
    private val settings: SettingsRepository,
    credentials: CredentialRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(SimState())
    val state: StateFlow<SimState> = _state
    val openAiAvailable = kotlinx.coroutines.flow.combine(credentials.configuredKeys, settings.integrationConfig) { keys, cfg ->
        when (cfg.aiProvider) {
            com.sapnaskitchen.aiagent.domain.model.AiProvider.GEMINI -> CredentialKey.GEMINI_API_KEY in keys
            com.sapnaskitchen.aiagent.domain.model.AiProvider.OPENAI -> CredentialKey.OPENAI_API_KEY in keys
            com.sapnaskitchen.aiagent.domain.model.AiProvider.GROK -> false
        }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setUseOpenAi(on: Boolean) = _state.update { it.copy(useOpenAi = on) }
    fun reset() = _state.update { SimState(useOpenAi = it.useOpenAi) }

    fun send(text: String) {
        val msg = text.trim()
        if (msg.isEmpty() || _state.value.busy) return
        _state.update { it.copy(lines = it.lines + SimLine(SimSpeaker.CUSTOMER, msg), busy = true) }
        viewModelScope.launch {
            val model: LanguageModel = if (_state.value.useOpenAi) openAi else simulated
            val items = menu.observeMenu().first()
            val owner = settings.settings.first()
            val session = _state.value.session
            val out = mutableListOf<SimLine>()
            var next = session
            when (val r = model.understand(msg, items, session)) {
                is ModelResult.Failed -> out += SimLine(SimSpeaker.SYSTEM, "Live AI failed: ${r.message}. No reply was generated.")
                is ModelResult.Understood -> {
                    val u = r.understanding
                    out += SimLine(SimSpeaker.SYSTEM, "Understood: ${u.intent} · ${u.language.label} · confidence ${"%.2f".format(u.confidence)}" +
                        if (u.items.isNotEmpty()) " · items: " + u.items.joinToString { "${it.quantity}× ${it.name}" } else "")
                    val d = AgentBrain.decide(session, u, items, owner)
                    next = d.session
                    out += SimLine(SimSpeaker.AGENT, d.reply)
                    d.effects.forEach { e ->
                        out += SimLine(SimSpeaker.SYSTEM, when (e) {
                            is AgentEffect.SubmitOrder -> "Simulation: in live mode an order would now be created for owner review. Nothing was saved."
                            is AgentEffect.RecordPriorityRequest -> "Simulation: priority request would be recorded (\"${e.note.take(60)}\")."
                            is AgentEffect.Escalate -> "Simulation: chat would be handed to the owner (${e.reason}). AI stops replying."
                        })
                    }
                }
            }
            _state.update { it.copy(lines = it.lines + out, session = next, busy = false) }
        }
    }
}

@Composable
fun AiSimulatorScreen(onBack: () -> Unit, vm: AiSimulatorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val keyAvailable by vm.openAiAvailable.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(s.lines.size) { if (s.lines.isNotEmpty()) list.animateScrollToItem(s.lines.size - 1) }

    SkScreen(
        title = "AI test chat",
        subtitle = "Stage: ${s.session.stage.name.lowercase().replace('_', ' ')}",
        onBack = onBack,
        actions = { IconButton(onClick = vm::reset) { Icon(Icons.Default.RestartAlt, "Restart conversation") } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = Spacing.screen)) {
            InfoBanner("Test only — nothing is sent to customers and no orders are saved.", StatusTone.Info, icon = Icons.Default.Science)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), modifier = Modifier.padding(vertical = Spacing.sm)) {
                FilterChip(selected = !s.useOpenAi, onClick = { vm.setUseOpenAi(false) }, label = { Text("Offline simulation") })
                FilterChip(selected = s.useOpenAi, enabled = keyAvailable, onClick = { vm.setUseOpenAi(true) },
                    label = { Text(if (keyAvailable) "Live AI (selected provider)" else "Live AI · no key") })
            }
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (s.lines.isEmpty()) item {
                    Text("Type as a customer would, e.g. \"Hi\", \"mujhe 2 thali chahiye\", \"मेनू भेजो\", \"કેટલા વાગ્યે આવશે?\"",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(s.lines) { Bubble(it) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Spacing.sm)) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Customer message") }, maxLines = 4)
                IconButton(onClick = { vm.send(input); input = "" }, enabled = input.isNotBlank() && !s.busy) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send")
                }
            }
        }
    }
}

@Composable
private fun Bubble(line: SimLine) {
    val (align, color) = when (line.speaker) {
        SimSpeaker.CUSTOMER -> Alignment.CenterEnd to MaterialTheme.colorScheme.primaryContainer
        SimSpeaker.AGENT -> Alignment.CenterStart to MaterialTheme.colorScheme.surfaceContainerHigh
        SimSpeaker.SYSTEM -> Alignment.Center to MaterialTheme.colorScheme.tertiaryContainer
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        Surface(color = color, shape = MaterialTheme.shapes.medium, modifier = Modifier.widthIn(max = 320.dp)) {
            Text(line.text, Modifier.padding(Spacing.md),
                style = if (line.speaker == SimSpeaker.SYSTEM) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium)
        }
    }
}
