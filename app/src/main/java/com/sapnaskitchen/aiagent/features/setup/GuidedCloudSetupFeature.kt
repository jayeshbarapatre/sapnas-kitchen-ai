package com.sapnaskitchen.aiagent.features.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.validation.SecretValidator
import com.sapnaskitchen.aiagent.core.validation.UrlValidator
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.ManageCredentialsUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.TestIntegrationUseCase
import com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CloudSetupUiState(
    val backendUrl: String = "",
    val savedTokenMask: String? = null,
    val backendState: ConnectionState = ConnectionState.NOT_CONFIGURED,
    val backendMessage: String? = null,
    val businessWhatsApp: String = "+91 88660 21829",
    val chefWhatsApp: String = "+91 74900 70723",
    val urlError: String? = null,
    val tokenError: String? = null,
    val busy: Boolean = false,
)

@HiltViewModel
class GuidedCloudSetupViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val credentials: CredentialRepository,
    private val manageCredentials: ManageCredentialsUseCase,
    private val testIntegration: TestIntegrationUseCase,
    observeHealth: ObserveIntegrationHealthUseCase,
    val syncEngine: BackendSyncEngine,
) : ViewModel() {
    private val localErrors = MutableStateFlow<Pair<String?, String?>>(null to null)
    private val busy = MutableStateFlow(false)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val ui = combine(
        settingsRepository.integrationConfig,
        settingsRepository.settings,
        observeHealth(),
        credentials.configuredKeys,
        combine(localErrors, busy) { e, b -> e to b },
    ) { cfg, owner, healthList, keys, (errs, isBusy) ->
        val bh = healthList.firstOrNull { it.type == IntegrationType.BACKEND }
        val mask = if (CredentialKey.BACKEND_API_TOKEN in keys) "Saved (Android Keystore)" else null
        CloudSetupUiState(
            backendUrl = cfg.backendBaseUrl,
            savedTokenMask = mask,
            backendState = bh?.state ?: ConnectionState.NOT_CONFIGURED,
            backendMessage = bh?.message,
            businessWhatsApp = owner.businessWhatsAppNumber,
            chefWhatsApp = owner.operatorNumber,
            urlError = errs.first,
            tokenError = errs.second,
            busy = isBusy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CloudSetupUiState())

    val syncState = syncEngine.state

    init {
        viewModelScope.launch {
            syncEngine.fetchSetupStatus()
        }
    }

    fun connectAndSync(urlInput: String, tokenInput: String) = viewModelScope.launch {
        val cleanUrl = urlInput.trim().trimEnd('/')
        val isLocal = cleanUrl.startsWith("http://10.0.2.2") || cleanUrl.startsWith("http://127.0.0.1") || cleanUrl.startsWith("http://localhost")
        val urlErr = if (cleanUrl.isBlank()) "Enter your backend URL" else if (!isLocal) UrlValidator.httpsUrl(cleanUrl).error else null
        val cleanToken = tokenInput.trim()
        val hasExisting = credentials.get(CredentialKey.BACKEND_API_TOKEN) != null
        val tokErr = if (cleanToken.isBlank() && !hasExisting) "Enter BACKEND_API_TOKEN from your host" else null

        if (urlErr != null || tokErr != null) {
            localErrors.value = urlErr to tokErr
            return@launch
        }
        localErrors.value = null to null
        busy.value = true
        try {
            manageCredentials.updateConfig(IntegrationType.BACKEND) { it.copy(backendBaseUrl = cleanUrl) }
            if (cleanToken.isNotBlank()) {
                manageCredentials.save(IntegrationType.BACKEND, cleanToken)
            }
            val testRes = testIntegration(IntegrationType.BACKEND)
            if (testRes.success) {
                val synced = syncEngine.syncNow()
                _messages.send(synced.getOrElse { testRes.message })
            } else {
                _messages.send("Connection failed: ${testRes.message}")
            }
        } finally {
            busy.value = false
        }
    }

    fun connectFromLink(linkInput: String) = viewModelScope.launch {
        busy.value = true
        try {
            val res = syncEngine.pairFromSetupLink(linkInput)
            _messages.send(res.getOrElse { it.message ?: "Could not connect with setup link" })
        } finally {
            busy.value = false
        }
    }

    fun refreshSync() = viewModelScope.launch {
        busy.value = true
        try {
            val res = syncEngine.syncNow()
            _messages.send(res.getOrElse { it.message ?: "Sync failed" })
        } finally {
            busy.value = false
        }
    }
}

@Composable
fun GuidedCloudSetupScreen(
    onBack: () -> Unit,
    onOpenNotificationsPermission: () -> Unit,
    onOpenDashboard: () -> Unit,
    vm: GuidedCloudSetupViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    var urlInput by rememberSaveable(ui.backendUrl) {
        mutableStateOf(ui.backendUrl.ifBlank { "https://sapnas-kitchen-ai-backend.onrender.com" })
    }
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var setupLinkInput by rememberSaveable { mutableStateOf("") }

    val setup = sync.setupStatus
    val webhookPreview = if (urlInput.isNotBlank()) "${urlInput.trim().trimEnd('/')}/webhook/whatsapp" else "https://YOUR-CLOUD-URL/webhook/whatsapp"

    SkScreen(
        title = "Cloud & Meta Setup",
        subtitle = "Simple 4-step owner guide (no coding required)",
        onBack = onBack,
        messages = vm.messages,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                InfoBanner(
                    "Everything inside this app and the 24/7 cloud server is ready. Only complete the manual account steps below that require your own login/approval.",
                    StatusTone.Info,
                )
            }

            item { SectionHeader("Step 1 · Connect Your 24/7 Backend Server") }
            item {
                SkCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Backend Connection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        StatusPill(
                            ui.backendState.label,
                            when (ui.backendState) {
                                ConnectionState.CONNECTED -> StatusTone.Success
                                ConnectionState.FAILED -> StatusTone.Danger
                                else -> StatusTone.Warning
                            },
                        )
                    }
                    ui.backendMessage?.let {
                        Spacer(Modifier.height(Spacing.xs))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    SkTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = "Backend URL (from Render / Railway)",
                        error = ui.urlError,
                        supporting = "Your 24/7 Render cloud server URL (pre-filled)",
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    SkTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = if (ui.savedTokenMask != null) "Owner API Token (${ui.savedTokenMask})" else "Owner API Token (BACKEND_API_TOKEN)",
                        secret = true,
                        error = ui.tokenError,
                        supporting = "Stored encrypted with Android Keystore on this phone.",
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    PrimaryButton(
                        text = if (ui.busy) "Connecting & Syncing…" else "Connect & Auto-Sync Dashboard",
                        onClick = { vm.connectAndSync(urlInput, tokenInput) },
                        modifier = Modifier.fillMaxWidth(),
                        loading = ui.busy,
                    )
                    if (ui.backendState == ConnectionState.CONNECTED) {
                        Spacer(Modifier.height(Spacing.xs))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                            SecondaryButton("Sync Now", vm::refreshSync, Modifier.weight(1f))
                            SecondaryButton("Open Dashboard", onOpenDashboard, Modifier.weight(1f))
                        }
                    } else {
                        Spacer(Modifier.height(Spacing.sm))
                        SkTextField(
                            value = setupLinkInput,
                            onValueChange = { setupLinkInput = it },
                            label = "Or paste 1-Tap Setup Link (optional)",
                            supporting = "sapnaskitchen://connect?url=...&token=...",
                        )
                        if (setupLinkInput.isNotBlank()) {
                            Spacer(Modifier.height(Spacing.xs))
                            SecondaryButton(
                                "Connect with 1-Tap Link",
                                { vm.connectFromLink(setupLinkInput) },
                                Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item { SectionHeader("Step 2 · Meta WhatsApp Cloud API & Webhook") }
            item {
                SkCard {
                    StatusRow("WhatsApp Cloud API", setup?.whatsAppCloudConfigured == true, "Connected", "Needs Token & Phone ID")
                    StatusRow("Webhook Signature (HMAC)", setup?.webhookVerificationReady == true, "Ready", "Needs App Secret & Verify Token")
                    Spacer(Modifier.height(Spacing.xs))
                    KeyValueRow("Business WhatsApp", ui.businessWhatsApp)
                    KeyValueRow("Chef WhatsApp", ui.chefWhatsApp)
                    KeyValueRow("Webhook URL", webhookPreview)
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        "In Meta Developers -> WhatsApp -> Configuration, paste the Webhook URL above and set Verify Token = WHATSAPP_VERIFY_TOKEN, then subscribe to 'messages'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionHeader("Step 3 · Live Integration Readiness") }
            item {
                SkCard {
                    val statuses = setup?.integrationStatuses.orEmpty()
                    IntegrationStatusLabelRow(
                        "Cloud Database & Webhooks",
                        statuses["cloudDatabaseAndWebhook"] ?: if (ui.backendState == ConnectionState.CONNECTED) "CONNECTED AND VERIFIED" else "CREDENTIALS REQUIRED",
                    )
                    IntegrationStatusLabelRow(
                        "WhatsApp Business Cloud API",
                        statuses["whatsAppCloudApi"] ?: if (setup?.whatsAppCloudConfigured == true) "CONNECTED AND VERIFIED" else "NEEDS MY APPROVAL",
                    )
                    IntegrationStatusLabelRow(
                        "AI Assistant (${setup?.aiProvider ?: "Gemini"})",
                        statuses["aiAssistant"] ?: "CREDENTIALS REQUIRED",
                    )
                    IntegrationStatusLabelRow(
                        "Google Maps / Geocoding",
                        statuses["googleMapsGeocoding"] ?: if (setup?.googleMapsConfigured == true) "CONNECTED AND VERIFIED" else "CREDENTIALS REQUIRED",
                    )
                    IntegrationStatusLabelRow(
                        "Porter Partner Delivery",
                        statuses["porterDelivery"] ?: "CREDENTIALS REQUIRED",
                    )
                    IntegrationStatusLabelRow(
                        "Payment Gateway Webhook",
                        statuses["paymentGateway"] ?: "CREDENTIALS REQUIRED",
                    )
                    IntegrationStatusLabelRow(
                        "Push Notifications (FCM)",
                        statuses["pushNotifications"] ?: "CREDENTIALS REQUIRED",
                    )
                    if (setup != null) {
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            if (setup.dryRun) "Safety Mode: MOCK / TEST MODE is ON (no live messages, payments, or Porter calls fire)."
                            else "LIVE MODE: DRY_RUN is OFF.",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (setup.dryRun) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            item { SectionHeader("Step 4 · What You Still Need to Provide") }
            item {
                SkCard {
                    val missing = setup?.missingCredentials ?: listOf(
                        "BACKEND_API_TOKEN + Cloud Backend URL (from Render/Railway deploy)",
                        "WHATSAPP_ACCESS_TOKEN + WHATSAPP_PHONE_NUMBER_ID + META_APP_SECRET",
                        "GEMINI_API_KEY (or OPENAI_API_KEY)",
                        "PORTER_API_KEY + PAYMENT_WEBHOOK_SECRET + FIREBASE_SERVICE_ACCOUNT_JSON",
                    )
                    if (missing.isEmpty()) {
                        StatusPill("All backend credentials configured!", StatusTone.Success)
                    } else {
                        Text("Missing Cloud Environment Variables:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(Spacing.xs))
                        missing.forEach { m ->
                            Text("• $m", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = Spacing.xxs))
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    Text("Required Meta Approvals:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val approvals = setup?.requiredMetaApprovals ?: listOf(
                        "Meta Business Manager verification for Sapna's Kitchen (+91 88660 21829)",
                        "Permanent System User token with whatsapp_business_messaging scope",
                        "Webhook subscription to 'messages' on your cloud HTTPS URL",
                        "WhatsApp Utility Templates approved for Chef & Order alerts outside 24h",
                    )
                    approvals.forEach { a ->
                        Text("• $a", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = Spacing.xxs))
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    SecondaryButton("Check Phone Notification Permission", onOpenNotificationsPermission, Modifier.fillMaxWidth())
                }
            }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
    }
}

@Composable
private fun IntegrationStatusLabelRow(label: String, statusLabel: String) {
    val tone = when (statusLabel) {
        "CONNECTED AND VERIFIED" -> StatusTone.Success
        "MOCK / TEST MODE" -> StatusTone.Info
        "API NOT AVAILABLE" -> StatusTone.Danger
        else -> StatusTone.Warning
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        StatusPill(statusLabel, tone)
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean, okText: String, failText: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        StatusPill(if (ok) okText else failText, if (ok) StatusTone.Success else StatusTone.Warning)
    }
}
