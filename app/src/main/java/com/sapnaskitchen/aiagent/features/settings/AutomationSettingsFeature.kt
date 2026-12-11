package com.sapnaskitchen.aiagent.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.EventRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AutomationSettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    events: EventRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    val settings = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val config = settingsRepository.integrationConfig.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val events = events.observeAutomationEvents(30).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setCapture(on: Boolean, accessGranted: Boolean) = viewModelScope.launch {
        if (on && !accessGranted) { _messages.send("Grant Notification Access first."); return@launch }
        settingsRepository.update { it.copy(whatsAppCaptureEnabled = on) }
        audit.log(AuditCategory.AUTOMATION, "WhatsApp capture ${if (on) "enabled" else "disabled"}")
    }

    fun setCommands(on: Boolean) = viewModelScope.launch {
        val s = settings.value ?: return@launch
        if (on && s.operatorNumber.isBlank() && s.operatorDisplayName.isBlank()) {
            _messages.send("Set the operator number (Business profile) or the operator's contact name first."); return@launch
        }
        settingsRepository.update { it.copy(kitchenCommandsEnabled = on) }
        audit.log(AuditCategory.AUTOMATION, "Kitchen READY commands ${if (on) "enabled" else "disabled"}")
    }

    fun save(operatorName: String, model: String) = viewModelScope.launch {
        settingsRepository.update { it.copy(operatorDisplayName = operatorName.trim().take(60)) }
        settingsRepository.updateIntegrationConfig { it.copy(openAiModel = model.trim().ifBlank { IntegrationConfig.DEFAULT_OPENAI_MODEL }) }
        audit.log(AuditCategory.SETTINGS, "Automation settings saved")
        _messages.send("Saved")
    }
}

@Composable
fun AutomationSettingsScreen(onBack: () -> Unit, vm: AutomationSettingsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(ExternalApps.isNotificationAccessGranted(context)) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { access = ExternalApps.isNotificationAccessGranted(context) } }

    SkScreen(title = "WhatsApp automation", onBack = onBack, messages = vm.messages) { padding ->
        val settings = s ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        val config = cfg ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        var operatorName by remember(settings.operatorDisplayName) { mutableStateOf(settings.operatorDisplayName) }
        var model by remember(config.openAiModel) { mutableStateOf(config.openAiModel) }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            InfoBanner(
                "The app reads WhatsApp notifications on this phone. It never sends messages by itself: AI replies are drafts you send from WhatsApp.",
                StatusTone.Info,
            )
            SectionHeader("Message capture")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                KeyValueRow("Notification Access", if (access) "Granted" else "Not granted")
                if (!access) PrimaryButton("Grant Notification Access", { ExternalApps.openNotificationAccessSettings(context) }, Modifier.fillMaxWidth())
                ToggleRow("Capture WhatsApp messages", settings.whatsAppCaptureEnabled, { vm.setCapture(it, access) },
                    subtitle = "One-to-one chats only. Groups are ignored. Stored only on this phone.", icon = Icons.Default.NotificationsActive)
            }
            SectionHeader("Kitchen READY commands")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                Text("When the authorized operator sends \"<customer phone> READY\" (or \"<order no.> READY\") on WhatsApp, the matching order is marked READY. " +
                    "If no single order matches, nothing changes and you are alerted. Delivery is never booked automatically.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(Spacing.sm))
                KeyValueRow("Operator number", settings.operatorNumber.ifBlank { null }?.let { "Set (ending ${it.takeLast(4)})" } ?: "Not set — Business profile")
                SkTextField(operatorName, { operatorName = it }, "Operator's contact name in WhatsApp (optional)",
                    supporting = "Needed if the operator is saved as a contact, because notifications then show the name, not the number.")
                ToggleRow("Accept READY commands", settings.kitchenCommandsEnabled, vm::setCommands, icon = Icons.Default.SoupKitchen)
            }
            SectionHeader("AI model")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SkTextField(model, { model = it }, "OpenAI model", supporting = "Default ${IntegrationConfig.DEFAULT_OPENAI_MODEL}. The model only reads messages; prices and replies come from the app.",
                    leadingIcon = Icons.Default.SmartToy)
            }
            Spacer(Modifier.height(Spacing.md))
            PrimaryButton("Save", { vm.save(operatorName, model) }, Modifier.fillMaxWidth())
            SectionHeader("Recent automation events")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                if (events.isEmpty()) Text("None yet.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(Spacing.sm))
                events.forEach { e -> KeyValueRow("${e.status.label} · ${formatRelative(e.at)}", e.summary) }
            }
            Spacer(Modifier.height(Spacing.xxxl))
        }
    }
}
