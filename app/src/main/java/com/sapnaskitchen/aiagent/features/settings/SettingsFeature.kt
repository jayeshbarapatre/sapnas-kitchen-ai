@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.sapnaskitchen.aiagent.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.BuildConfig
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.core.location.CurrentLocationProvider
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.HeroCard
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SegmentedTabs
import com.sapnaskitchen.aiagent.coreui.components.SettingsRow
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkLogoMark
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.ThemeMode
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.features.settings.form.ApprovalsSection
import com.sapnaskitchen.aiagent.features.settings.form.BusinessSection
import com.sapnaskitchen.aiagent.features.settings.form.DeliverySection
import com.sapnaskitchen.aiagent.features.settings.form.OwnerForm
import com.sapnaskitchen.aiagent.features.settings.form.OwnerFormValidator
import com.sapnaskitchen.aiagent.features.settings.form.PickupSection
import com.sapnaskitchen.aiagent.features.settings.form.applyTo
import com.sapnaskitchen.aiagent.features.settings.form.fillPickupFromLocation
import com.sapnaskitchen.aiagent.features.settings.form.toForm
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ------------------------------------------------------------------ More hub (Clean 4-group Settings)

@Composable
fun MoreScreen(
    onPorter: () -> Unit,
    onMenu: () -> Unit,
    onReports: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    onCustomers: () -> Unit = {},
    onAiTest: () -> Unit = {},
    onKitchen: () -> Unit = {},
    onAiAgent: () -> Unit = {},
    onAiProvider: () -> Unit = {},
    onBusinessProfile: () -> Unit = {},
    onApiConfig: () -> Unit = {},
    onAutomation: () -> Unit = {},
    onMessaging: () -> Unit = {},
    onPermissions: () -> Unit = {},
    onBackup: () -> Unit = {},
    onAuditLog: () -> Unit = {},
    onIntegrationHealth: () -> Unit = {},
    onNotificationCenter: () -> Unit = {},
    onNotificationSettings: () -> Unit = {},
    onHumanIntervention: () -> Unit = {},
    onWorkflowSimulator: () -> Unit = {},
    onCloudSetup: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    SkScreen(title = "Settings", subtitle = "Business, AI and app controls") { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            HeroCard {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    SkLogoMark(48.dp)
                    Spacer(Modifier.padding(start = Spacing.md))
                    Column(Modifier.weight(1f)) {
                        Text(settings?.businessName ?: "Sapna's Kitchen", style = MaterialTheme.typography.titleLarge, color = SkBrand.tokens.heroOn)
                        Text("v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, color = SkBrand.tokens.heroMuted)
                    }
                }
                Spacer(Modifier.height(Spacing.md))
                SecondaryButton("Edit business profile & pickup", onBusinessProfile, Modifier.fillMaxWidth())
            }

            SectionHeader("Business & Menu")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Menu & dishes", subtitle = "Add dishes, prices and availability", icon = SkIcons.Restaurant, onClick = onMenu)
                SettingsRow("Kitchen board", subtitle = "Confirmed, preparing and ready queue", icon = SkIcons.CookingPot, onClick = onKitchen)
                SettingsRow("Customers", subtitle = "Saved addresses and order history", icon = SkIcons.Users, onClick = onCustomers)
                SettingsRow("Sales & analytics", subtitle = "Revenue, best sellers and trends", icon = SkIcons.Chart, onClick = onReports)
            }

            SectionHeader("AI & WhatsApp")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Cloud & Meta Setup (Checklist)", subtitle = "4-step owner guide, backend sync & approvals", icon = SkIcons.Shield, onClick = onCloudSetup)
                SettingsRow("Human Intervention Center", subtitle = "Takeover queue, agent assignment & AI lock", icon = SkIcons.Shield, onClick = onHumanIntervention)
                SettingsRow("Notification Center", subtitle = "Order, payment & critical takeover alerts", icon = SkIcons.Bell, onClick = onNotificationCenter)
                SettingsRow("Notification settings", subtitle = "Categories, critical policy, quiet hours & FCM", icon = SkIcons.Bell, onClick = onNotificationSettings)
                SettingsRow("AI assistant", subtitle = "Turn AI on/off and choose model", icon = SkIcons.Sparkle, onClick = onAiAgent)
                SettingsRow("WhatsApp & auto-replies", subtitle = "Message capture, payment QR and tracking", icon = SkIcons.Inbox, onClick = onMessaging)
                SettingsRow("API keys & integrations", subtitle = "Gemini, OpenAI, Maps, WhatsApp and Porter", icon = Icons.Default.Key, onClick = onApiConfig)
                SettingsRow("Try AI chat (safe test)", subtitle = "Test replies offline — nothing is sent", icon = Icons.Default.Science, onClick = onAiTest)
                SettingsRow("WhatsApp & Workflow Sandbox", subtitle = "Test webhook, chef, Porter, payment & alerts", icon = Icons.Default.Science, onClick = onWorkflowSimulator)
            }

            SectionHeader("Appearance & Permissions")
            settings?.let { s -> SkCard { ThemePicker(s.themeMode, vm::setTheme) } }
            Spacer(Modifier.height(Spacing.sm))
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Permissions & notifications", subtitle = "What the app can access and why", icon = SkIcons.Bell, onClick = onPermissions)
            }

            SectionHeader("Data & Info")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Backup & restore", subtitle = "Password-encrypted local backup", icon = Icons.Default.Backup, onClick = onBackup)
                SettingsRow("Connection health", subtitle = "Check Gemini, Maps, WhatsApp & Porter", icon = Icons.Default.MonitorHeart, onClick = onIntegrationHealth)
                SettingsRow("Activity log", subtitle = "History of owner actions on this phone", icon = Icons.Default.History, onClick = onAuditLog)
                SettingsRow("About & privacy", subtitle = "Version ${BuildConfig.VERSION_NAME}", icon = Icons.Default.Info, onClick = onAbout)
            }
            Spacer(Modifier.height(Spacing.xxxl))
        }
    }
}

@Composable
private fun ThemePicker(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        IconBadge(Icons.Default.DarkMode, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, 36)
        Column(Modifier.padding(start = Spacing.lg).weight(1f)) {
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            Text("Light, dark or follow the phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(Spacing.md))
    SegmentedTabs(ThemeMode.entries, mode, { it.label.substringBefore(" ") }, onSelect)
}

// ------------------------------------------------------------------ Settings hub

@HiltViewModel
class SettingsViewModel @Inject constructor(private val settingsRepository: SettingsRepository) : ViewModel() {
    val settings = settingsRepository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settingsRepository.update { it.copy(themeMode = mode) } }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onBusinessProfile: () -> Unit,
    onApiConfig: () -> Unit,
    onIntegrationHealth: () -> Unit,
    onPermissions: () -> Unit,
    onBackup: () -> Unit,
    onAuditLog: () -> Unit,
    onAbout: () -> Unit,
    onSetup: () -> Unit,
    onAutomation: () -> Unit = {},
    vm: SettingsViewModel = hiltViewModel(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    SkScreen(title = "Settings", onBack = onBack) { padding ->
        val s = settings ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            if (!s.setupCompleted) {
                InfoBanner("Initial setup is not complete.", StatusTone.Warning, actionLabel = "Finish setup", onAction = onSetup)
            }
            SectionHeader("Business")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Business profile", subtitle = "Address, pickup, numbers, delivery, approvals", icon = Icons.Default.Business, onClick = onBusinessProfile)
            }
            SectionHeader("Integrations")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("API configuration", subtitle = "OpenAI, Google Maps, WhatsApp, Porter", icon = Icons.Default.Key, onClick = onApiConfig)
                SettingsRow("Integration health", subtitle = "Verified connection status", icon = Icons.Default.MonitorHeart, onClick = onIntegrationHealth)
                SettingsRow("WhatsApp automation", subtitle = "Message capture, READY commands, AI model", icon = Icons.Default.Science, onClick = onAutomation)
            }
            SectionHeader("Privacy & security")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("Permissions", subtitle = "What the app can access and why", icon = Icons.Default.Shield, onClick = onPermissions)
                SettingsRow("Backup & restore", subtitle = "Password-encrypted backup file", icon = Icons.Default.Backup, onClick = onBackup)
                SettingsRow("Activity log", subtitle = "Local audit trail of owner actions", icon = Icons.Default.History, onClick = onAuditLog)
            }
            SectionHeader("Appearance")
            SkCard { ThemePicker(s.themeMode, vm::setTheme) }
            SectionHeader("App")
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                SettingsRow("About", subtitle = "Version ${BuildConfig.VERSION_NAME}", icon = Icons.Default.Info, onClick = onAbout)
            }
            Spacer(Modifier.height(Spacing.xxxl))
        }
    }
}

// ------------------------------------------------------------------ Business profile

data class ProfileUiState(
    val loaded: Boolean = false,
    val form: OwnerForm = OwnerForm(),
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val locating: Boolean = false,
    val dirty: Boolean = false,
)

@HiltViewModel
class BusinessProfileViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val ownerControl: OwnerControlUseCase,
    private val locationProvider: CurrentLocationProvider,
) : ViewModel() {
    val state = MutableStateFlow(ProfileUiState())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            state.update { it.copy(loaded = true, form = settingsRepository.settings.first().toForm()) }
        }
    }

    fun onChange(form: OwnerForm) = state.update { it.copy(form = form, errors = emptyMap(), dirty = true) }

    fun useCurrentLocation() = viewModelScope.launch {
        state.update { it.copy(locating = true) }
        val (form, msg) = fillPickupFromLocation(locationProvider, state.value.form)
        state.update { it.copy(form = form, locating = false, dirty = true) }
        _messages.send(msg)
    }

    fun save() = viewModelScope.launch {
        val form = state.value.form
        val errors = OwnerFormValidator.validate(form)
        if (errors.isNotEmpty()) {
            state.update { it.copy(errors = errors) }
            _messages.send("Please fix the highlighted fields")
            return@launch
        }
        state.update { it.copy(saving = true) }
        val base: OwnerSettings = settingsRepository.settings.first()
        when (val r = ownerControl.saveOwnerSettings(form.applyTo(base))) {
            ActionResult.Success -> { state.update { it.copy(dirty = false) }; _messages.send("Business profile saved") }
            is ActionResult.Blocked -> _messages.send(r.message)
        }
        state.update { it.copy(saving = false) }
    }
}

@Composable
fun BusinessProfileScreen(onBack: () -> Unit, vm: BusinessProfileViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    SkScreen(
        title = "Business profile",
        onBack = onBack,
        messages = vm.messages,
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                PrimaryButton("Save changes", vm::save,
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Spacing.lg),
                    loading = state.saving, enabled = state.dirty, icon = Icons.Default.Save)
            }
        },
    ) { padding ->
        if (!state.loaded) { LoadingState(Modifier.padding(padding)); return@SkScreen }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen)) {
            SectionHeader("Business")
            BusinessSection(state.form, state.errors, vm::onChange)
            SectionHeader("Porter pickup")
            PickupSection(state.form, state.errors, vm::onChange, state.locating, { vm.useCurrentLocation() })
            SectionHeader("Delivery")
            DeliverySection(state.form, state.errors, vm::onChange)
            SectionHeader("Owner approvals")
            ApprovalsSection(state.form, state.errors, vm::onChange)
            Spacer(Modifier.height(Spacing.xxl))
        }
    }
}

// ------------------------------------------------------------------ Audit log

@HiltViewModel
class AuditLogViewModel @Inject constructor(audit: AuditRepository) : ViewModel() {
    val entries = audit.observeRecent(300).map<List<AuditEntry>, List<AuditEntry>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun AuditLogScreen(onBack: () -> Unit, vm: AuditLogViewModel = hiltViewModel()) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    SkScreen(title = "Activity log", subtitle = "Stored only on this phone · 180 days", onBack = onBack) { padding ->
        val list = entries
        when {
            list == null -> LoadingState(Modifier.padding(padding))
            list.isEmpty() -> EmptyState(Icons.Default.History, "No activity yet", "Owner actions like opening the kitchen or saving keys are recorded here. Secret values are never logged.", Modifier.padding(padding))
            else -> LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(list, key = { it.id }) { e ->
                    SkCard(contentPadding = PaddingValues(Spacing.md)) {
                        Row {
                            Text(e.action, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(e.category.name.lowercase().replaceFirstChar { it.uppercase() },
                                if (e.category == AuditCategory.SECURITY) StatusTone.Warning else StatusTone.Neutral)
                        }
                        if (e.details.isNotBlank()) Text(e.details, style = MaterialTheme.typography.bodySmall)
                        Text(formatDateTime(e.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ About

@Composable
fun AboutScreen(onBack: () -> Unit) {
    SkScreen(title = "About", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            SkCard {
                SkLogoMark(64.dp)
                Spacer(Modifier.height(Spacing.md))
                Text("Sapna's Kitchen AI Agent", style = MaterialTheme.typography.titleLarge)
                Text("Owner app for orders, kitchen and deliveries", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Spacing.md))
                KeyValueRow("Version", BuildConfig.VERSION_NAME)
                KeyValueRow("Build", "${BuildConfig.VERSION_CODE} · ${BuildConfig.BUILD_TYPE}")
                KeyValueRow("Package", BuildConfig.APPLICATION_ID)
            }
            SkCard {
                Row { IconBadge(Icons.Default.Storage, MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer, 36)
                    Text("Local-first", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Spacing.md)) }
                Spacer(Modifier.height(Spacing.sm))
                Text("All orders, menu, settings and logs are stored only on this phone. There is no cloud backend. The app connects to the internet only for services you configure: OpenAI, Google Maps, WhatsApp (Meta) and Porter.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            SkCard {
                Row { IconBadge(Icons.Default.Security, MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer, 36)
                    Text("Credentials", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Spacing.md)) }
                Spacer(Modifier.height(Spacing.sm))
                Text("API keys are encrypted with a key held in the Android Keystore. They are excluded from Android backups and from app backup files, and are never written to logs.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
