package com.sapnaskitchen.aiagent.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.app.navigation.Route
import com.sapnaskitchen.aiagent.automation.HealthCheckScheduler
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.core.validation.FieldValidation
import com.sapnaskitchen.aiagent.core.validation.SecretValidator
import com.sapnaskitchen.aiagent.core.validation.UrlValidator
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.icon
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.ManageCredentialsUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.TestIntegrationUseCase
import com.sapnaskitchen.aiagent.domain.usecase.credentialKey
import com.sapnaskitchen.aiagent.features.dashboard.IntegrationRow
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Re-runs [onResume] whenever the screen comes back to the foreground (e.g. from system settings). */
@Composable
fun OnResume(onResume: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) onResume() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Display state that adds the transient TESTING state on top of persisted health. */
fun IntegrationHealth.withTesting(testing: Set<IntegrationType>) =
    if (type in testing) copy(state = ConnectionState.TESTING) else this

// ------------------------------------------------------------------ API configuration hub

@HiltViewModel
class ApiConfigViewModel @Inject constructor(observeHealth: ObserveIntegrationHealthUseCase) : ViewModel() {
    val health = observeHealth().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun ApiConfigurationScreen(onBack: () -> Unit, onOpen: (IntegrationType) -> Unit, vm: ApiConfigViewModel = hiltViewModel()) {
    val health by vm.health.collectAsStateWithLifecycle()
    SkScreen(title = "API configuration", onBack = onBack) { padding ->
        val list = health ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item {
                InfoBanner(
                    "Keys are encrypted on this phone with Android Keystore. A service shows Connected only after a real test succeeds.",
                    StatusTone.Info, icon = Icons.Default.Lock,
                )
            }
            items(list, key = { it.type }) { h -> IntegrationRow(h) { onOpen(h.type) } }
        }
    }
}

// ------------------------------------------------------------------ Detail

data class ApiDetailUiState(
    val type: IntegrationType,
    val health: IntegrationHealth? = null,
    val savedSecretMask: String? = null,
    val secretInput: String = "",
    val secretValidation: FieldValidation = FieldValidation.Ok,
    val config: IntegrationConfig = IntegrationConfig(),
    val configDirty: Boolean = false,
    val configErrors: Map<String, String> = emptyMap(),
    val testing: Boolean = false,
    val saving: Boolean = false,
)

@HiltViewModel
class ApiConfigDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeHealth: ObserveIntegrationHealthUseCase,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val manage: ManageCredentialsUseCase,
    private val testIntegration: TestIntegrationUseCase,
) : ViewModel() {
    val type: IntegrationType = IntegrationType.valueOf(savedStateHandle.toRoute<Route.ApiConfigDetail>().integration)
    private val local = MutableStateFlow(ApiDetailUiState(type))
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val state = combine(local, observeHealth()) { l, h ->
        l.copy(health = h.firstOrNull { it.type == type }?.let { if (l.testing) it.copy(state = ConnectionState.TESTING) else it })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ApiDetailUiState(type))

    init {
        viewModelScope.launch {
            local.update { it.copy(config = settingsRepository.integrationConfig.first()) }
            refreshMask()
        }
    }

    private suspend fun refreshMask() {
        val secret = credentials.get(type.credentialKey())
        local.update { it.copy(savedSecretMask = secret?.let(SecretValidator::mask)) }
    }

    fun onSecretInput(v: String) = local.update { it.copy(secretInput = v, secretValidation = FieldValidation.Ok) }

    fun saveSecret() = viewModelScope.launch {
        val input = local.value.secretInput.trim()
        val validation = when (type) {
            IntegrationType.OPENAI -> SecretValidator.validateOpenAiKey(input)
            IntegrationType.GEMINI -> SecretValidator.validateGeminiKey(input)
            IntegrationType.MAPS -> SecretValidator.validateGoogleMapsKey(input)
            IntegrationType.WHATSAPP -> SecretValidator.validateGeneric(input, "Access token")
            IntegrationType.PORTER -> SecretValidator.validateGeneric(input, "API key")
            IntegrationType.BACKEND -> SecretValidator.validateGeneric(input, "Backend API token")
        }
        local.update { it.copy(secretValidation = validation) }
        if (!validation.isValid) return@launch
        local.update { it.copy(saving = true) }
        manage.save(type, input)
        local.update { it.copy(saving = false, secretInput = "") }
        refreshMask()
        _messages.send("Saved securely. Run a connection test to verify it.")
    }

    fun removeSecret() = viewModelScope.launch {
        manage.remove(type)
        refreshMask()
        _messages.send("Removed. Dependent automation has been switched off.")
    }

    fun updateConfig(transform: (IntegrationConfig) -> IntegrationConfig) =
        local.update { it.copy(config = transform(it.config), configDirty = true, configErrors = emptyMap()) }

    fun saveConfig() = viewModelScope.launch {
        val c = local.value.config
        val errors = buildMap {
            when (type) {
                IntegrationType.WHATSAPP -> {
                    if (c.whatsAppPhoneNumberId.isNotBlank() && !c.whatsAppPhoneNumberId.trim().all(Char::isDigit))
                        put("phoneId", "Phone number ID contains only digits")
                    if (!Regex("^v\\d+\\.\\d+$").matches(c.whatsAppGraphApiVersion.trim()))
                        put("version", "Use the form v23.0")
                }
                IntegrationType.PORTER -> UrlValidator.httpsUrl(c.porterBaseUrl).error?.let { put("baseUrl", it) }
                IntegrationType.BACKEND -> {
                    val u = c.backendBaseUrl.trim()
                    val isLocalTest = u.startsWith("http://10.0.2.2") || u.startsWith("http://127.0.0.1") || u.startsWith("http://localhost")
                    if (!isLocalTest) UrlValidator.httpsUrl(u).error?.let { put("backendUrl", it) }
                }
                else -> Unit
            }
        }
        if (errors.isNotEmpty()) { local.update { it.copy(configErrors = errors) }; return@launch }
            manage.updateConfig(type) {
            it.copy(
                whatsAppPhoneNumberId = c.whatsAppPhoneNumberId.trim(),
                whatsAppBusinessAccountId = c.whatsAppBusinessAccountId.trim(),
                whatsAppGraphApiVersion = c.whatsAppGraphApiVersion.trim(),
                porterBaseUrl = c.porterBaseUrl.trim().trimEnd('/'),
                backendBaseUrl = c.backendBaseUrl.trim().trimEnd('/'),
            )
        }
        local.update { it.copy(configDirty = false) }
        _messages.send("Configuration saved")
    }

    fun test() = viewModelScope.launch {
        if (local.value.testing) return@launch
        local.update { it.copy(testing = true) }
        val result = testIntegration(type)
        local.update { it.copy(testing = false) }
        _messages.send(if (result.success) "Connection verified" else "Test failed: ${result.message}")
    }
}

@Composable
fun ApiConfigDetailScreen(onBack: () -> Unit, onOpenBusinessProfile: () -> Unit, vm: ApiConfigDetailViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val type = state.type
    SkScreen(title = type.displayName, subtitle = type.shortDescription, onBack = onBack, messages = vm.messages) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            // Status
            SkCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(type.icon(), MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer)
                    Spacer(Modifier.width(Spacing.md))
                    Text("Connection status", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    state.health?.let { StatusPill(it.state.label, it.state.tone()) }
                }
                state.health?.let { h ->
                    Spacer(Modifier.height(Spacing.sm))
                    h.lastCheckedAt?.let { KeyValueRow("Last checked", formatDateTime(it)) }
                    h.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = if (h.state == ConnectionState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    if (h.missingItems.isNotEmpty()) {
                        Text("Missing: " + h.missingItems.joinToString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(Spacing.md))
                    PrimaryButton(
                        if (state.testing) "Testing…" else "Test connection", vm::test, Modifier.fillMaxWidth(),
                        enabled = h.state != ConnectionState.NOT_CONFIGURED, loading = state.testing, icon = Icons.Default.NetworkCheck,
                    )
                    if (type == IntegrationType.PORTER && h.missingItems.any { it.startsWith("Pickup") }) {
                        Spacer(Modifier.height(Spacing.sm))
                        SecondaryButton("Add pickup coordinates", onOpenBusinessProfile, Modifier.fillMaxWidth())
                    }
                }
            }

            // Credential
            SectionHeader(if (type == IntegrationType.WHATSAPP) "Access token" else "API key")
            SkCard {
                if (state.savedSecretMask != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Saved: ${state.savedSecretMask}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        StatusPill("Encrypted", StatusTone.Success)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                }
                SkTextField(
                    state.secretInput, vm::onSecretInput,
                    if (state.savedSecretMask == null) "Enter ${if (type == IntegrationType.WHATSAPP) "access token" else "API key"}" else "Replace with new value",
                    secret = true,
                    error = state.secretValidation.error,
                    supporting = state.secretValidation.warning,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    PrimaryButton("Save", vm::saveSecret, Modifier.weight(1f), enabled = state.secretInput.isNotBlank(), loading = state.saving, icon = Icons.Default.Save)
                    if (state.savedSecretMask != null) {
                        SecondaryButton("Remove", { confirmRemove = true }, Modifier.weight(1f), destructive = true, icon = Icons.Default.Delete)
                    }
                }
            }

            // Extra configuration
            when (type) {
                IntegrationType.WHATSAPP -> {
                    SectionHeader("WhatsApp Cloud API")
                    SkCard {
                        SkTextField(state.config.whatsAppPhoneNumberId, { v -> vm.updateConfig { it.copy(whatsAppPhoneNumberId = v) } },
                            "Phone number ID", error = state.configErrors["phoneId"], supporting = "From Meta Business → WhatsApp → API setup")
                        SkTextField(state.config.whatsAppBusinessAccountId, { v -> vm.updateConfig { it.copy(whatsAppBusinessAccountId = v) } },
                            "WhatsApp Business Account ID", supporting = "Optional")
                        SkTextField(state.config.whatsAppGraphApiVersion, { v -> vm.updateConfig { it.copy(whatsAppGraphApiVersion = v) } },
                            "Graph API version", error = state.configErrors["version"])
                        PrimaryButton("Save configuration", vm::saveConfig, Modifier.fillMaxWidth(), enabled = state.configDirty)
                    }
                    WhatsAppDeviceCard()
                }
                IntegrationType.PORTER -> {
                    SectionHeader("Porter partner API")
                    SkCard {
                        SkTextField(state.config.porterBaseUrl, { v -> vm.updateConfig { it.copy(porterBaseUrl = v) } },
                            "API base URL", error = state.configErrors["baseUrl"], supporting = "Provided by Porter with your API key")
                        PrimaryButton("Save configuration", vm::saveConfig, Modifier.fillMaxWidth(), enabled = state.configDirty)
                    }
                    SectionHeader("Manual booking fallback")
                    SkCard {
                        Text("Without API access you can always book riders in the Porter app and record the booking on the order.",
                            style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(Spacing.sm))
                        KeyValueRow("Porter app", if (ExternalApps.isInstalled(context, ExternalApps.PORTER)) "Installed" else "Not installed")
                        SecondaryButton("Open Porter", { ExternalApps.openPorter(context) }, Modifier.fillMaxWidth(), icon = Icons.Default.OpenInNew)
                    }
                }
                IntegrationType.BACKEND -> {
                    SectionHeader("Cloud server URL")
                    SkCard {
                        SkTextField(
                            state.config.backendBaseUrl,
                            { v -> vm.updateConfig { it.copy(backendBaseUrl = v) } },
                            "Backend URL (e.g. https://sapnas-kitchen.onrender.com)",
                            error = state.configErrors["backendUrl"],
                            supporting = "Paste your Render / Railway / Cloud Run URL. Dashboard syncs automatically once connected.",
                        )
                        PrimaryButton("Save URL", vm::saveConfig, Modifier.fillMaxWidth(), enabled = state.configDirty)
                    }
                }
                else -> Unit
            }

            SectionHeader("How to set up")
            SkCard { setupSteps(type).forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = Spacing.xxs)) } }
            Spacer(Modifier.height(Spacing.xxxl))
        }
    }
    if (confirmRemove) {
        ConfirmDialog("Remove ${type.displayName} credential?", "The key is deleted from this phone. Features that depend on it are switched off.",
            "Remove", vm::removeSecret, { confirmRemove = false }, destructive = true)
    }
}

@Composable
private fun WhatsAppDeviceCard() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    OnResume { tick++ }
    val access = remember(tick) { ExternalApps.isNotificationAccessGranted(context) }
    val business = remember(tick) { ExternalApps.isInstalled(context, ExternalApps.WHATSAPP_BUSINESS) }
    val personal = remember(tick) { ExternalApps.isInstalled(context, ExternalApps.WHATSAPP) }
    SectionHeader("On this phone")
    SkCard {
        Row { Text("WhatsApp Business app", Modifier.weight(1f)); StatusPill(if (business) "Installed" else "Not found", if (business) StatusTone.Success else StatusTone.Neutral) }
        Spacer(Modifier.height(Spacing.xs))
        Row { Text("WhatsApp app", Modifier.weight(1f)); StatusPill(if (personal) "Installed" else "Not found", if (personal) StatusTone.Success else StatusTone.Neutral) }
        Spacer(Modifier.height(Spacing.xs))
        Row { Text("Notification access", Modifier.weight(1f)); StatusPill(if (access) "Granted" else "Permission required", if (access) StatusTone.Success else StatusTone.Warning) }
        Spacer(Modifier.height(Spacing.sm))
        Text("Notification access lets the app read incoming WhatsApp Business messages once you turn on message capture.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Spacing.sm))
        SecondaryButton(if (access) "Manage notification access" else "Grant notification access",
            { ExternalApps.openNotificationAccessSettings(context) }, Modifier.fillMaxWidth())
    }
}

private fun setupSteps(type: IntegrationType): List<String> = when (type) {
    IntegrationType.GEMINI -> listOf(
        "Open aistudio.google.com with your Google account and choose Get API key → Create API key.",
        "Leave billing OFF on that Google Cloud project to stay on the free tier. The app never enables billing and never switches to a paid provider.",
        "Paste the key above (starts with \"AIza\" or \"AQ.\") and tap Save. It is encrypted on this phone and never written to logs.",
        "Tap Test connection. The app lists your available models (no tokens used) and checks that the selected model is offered to your key.",
        "Free-tier note: Google may use free-tier prompts to improve its products. Only the message text and menu names are sent — never phone numbers.",
    )
    IntegrationType.OPENAI -> listOf(
        "Sign in at platform.openai.com and add billing to the account.",
        "Open API keys and create a new secret key (it starts with \"sk-\").",
        "Paste it above and tap Save. The key is encrypted on this phone.",
        "Tap Test connection. Only a successful test marks OpenAI as Connected.",
    )
    IntegrationType.MAPS -> listOf(
        "In Google Cloud Console create or choose a project with billing enabled.",
        "Enable the Geocoding API (and Maps SDK / Distance Matrix for later phases).",
        "Create an API key under Credentials. Restrict it to the APIs you enabled.",
        "Paste it above, Save, then Test connection.",
    )
    IntegrationType.WHATSAPP -> listOf(
        "In Meta Business Suite set up the WhatsApp Cloud API for +91 88660 21829.",
        "Copy the Phone number ID from WhatsApp → API setup.",
        "Create a System User with a permanent access token that has whatsapp_business_messaging and whatsapp_business_management permissions.",
        "Paste the token and phone number ID above, Save, then Test connection. The test only reads your number's details; no message is sent.",
    )
    IntegrationType.PORTER -> listOf(
        "Porter's partner API is available to business accounts. Ask Porter for API access.",
        "Porter will provide an API key and base URL. Enter both above.",
        "Add pickup coordinates in Business profile — the test requests a fare quote from your pickup point.",
        "Tap Test connection. A quote is requested; no rider is booked.",
        "Until then, use Open Porter to book manually.",
    )
    IntegrationType.BACKEND -> listOf(
        "Deploy the backend/ folder to Render.com (or Railway/Cloud Run) using the included Blueprint/Dockerfile.",
        "Copy BACKEND_API_TOKEN from your host's Environment Variables and paste it under API key above.",
        "Copy your cloud HTTPS URL above and tap Test connection.",
        "Once Connected, the app automatically loads cloud orders, verified turnover, and takeover alerts.",
    )
}

// ------------------------------------------------------------------ Integration health

@HiltViewModel
class IntegrationHealthViewModel @Inject constructor(
    observeHealth: ObserveIntegrationHealthUseCase,
    private val settingsRepository: SettingsRepository,
    private val testIntegration: TestIntegrationUseCase,
    private val scheduler: HealthCheckScheduler,
) : ViewModel() {
    private val testing = MutableStateFlow<Set<IntegrationType>>(emptySet())
    val health = combine(observeHealth(), testing) { h, t -> h.map { it.withTesting(t) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val checksEnabled = combine(settingsRepository.settings, testing) { s, _ -> s.healthChecksEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun test(type: IntegrationType) = viewModelScope.launch {
        if (type in testing.value) return@launch
        testing.update { it + type }
        val r = testIntegration(type)
        testing.update { it - type }
        _messages.send("${type.displayName}: ${if (r.success) "verified" else "failed"}")
    }

    fun testAll() = viewModelScope.launch {
        val targets = health.value.orEmpty().filter { it.state != ConnectionState.NOT_CONFIGURED }.map { it.type }
        if (targets.isEmpty()) { _messages.send("Nothing to test — configure an integration first"); return@launch }
        targets.forEach { test(it) }
    }

    fun setChecks(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.update { it.copy(healthChecksEnabled = enabled) }
        scheduler.apply(enabled)
        _messages.send(if (enabled) "Automatic checks every 6 hours (when online)" else "Automatic checks off")
    }
}

@Composable
fun IntegrationHealthScreen(onBack: () -> Unit, onOpen: (IntegrationType) -> Unit, vm: IntegrationHealthViewModel = hiltViewModel()) {
    val health by vm.health.collectAsStateWithLifecycle()
    val checks by vm.checksEnabled.collectAsStateWithLifecycle()
    SkScreen(title = "Integration health", onBack = onBack, messages = vm.messages) { padding ->
        val list = health ?: run { LoadingState(Modifier.padding(padding)); return@SkScreen }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item {
                val connected = list.count { it.state == ConnectionState.CONNECTED }
                SkCard {
                    Text("$connected of ${list.size} verified", style = MaterialTheme.typography.headlineSmall)
                    Text("Statuses come only from real tests against each provider.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Spacing.md))
                    PrimaryButton("Test all configured", vm::testAll, Modifier.fillMaxWidth(), icon = Icons.Default.NetworkCheck)
                }
            }
            items(list, key = { it.type }) { h ->
                SkCard(onClick = { onOpen(h.type) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(h.type.icon(), MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer, 36)
                        Spacer(Modifier.width(Spacing.md))
                        Text(h.type.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(h.state.label, h.state.tone())
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    when {
                        h.missingItems.isNotEmpty() -> Text("Missing: ${h.missingItems.joinToString()}", style = MaterialTheme.typography.bodySmall)
                        h.message != null -> Text(h.message, style = MaterialTheme.typography.bodySmall)
                        else -> Text("Not tested yet.", style = MaterialTheme.typography.bodySmall)
                    }
                    h.lastCheckedAt?.let { Text("Checked ${formatDateTime(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (h.state != ConnectionState.NOT_CONFIGURED) {
                        Spacer(Modifier.height(Spacing.sm))
                        SecondaryButton(if (h.state == ConnectionState.TESTING) "Testing…" else "Test now", { vm.test(h.type) },
                            Modifier.fillMaxWidth(), enabled = h.state != ConnectionState.TESTING)
                    }
                }
            }
            item {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    ToggleRow("Automatic health checks", checks, vm::setChecks,
                        subtitle = "Re-test configured services every 6 hours and notify you of failures. Uses a little data.")
                }
            }
        }
    }
}
