package com.sapnaskitchen.aiagent.features.setup

import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.location.CurrentLocationProvider
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.features.settings.form.ApprovalsSection
import com.sapnaskitchen.aiagent.features.settings.form.BusinessSection
import com.sapnaskitchen.aiagent.features.settings.form.DeliverySection
import com.sapnaskitchen.aiagent.features.settings.form.FormSection
import com.sapnaskitchen.aiagent.features.settings.form.OwnerForm
import com.sapnaskitchen.aiagent.features.settings.form.OwnerFormValidator
import com.sapnaskitchen.aiagent.features.settings.form.PickupSection
import com.sapnaskitchen.aiagent.features.settings.form.applyTo
import com.sapnaskitchen.aiagent.features.settings.form.fillPickupFromLocation
import com.sapnaskitchen.aiagent.features.settings.form.toForm
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SetupStep(val title: String, val section: FormSection?) {
    WELCOME("Welcome", null),
    BUSINESS("Business details", FormSection.BUSINESS),
    PICKUP("Porter pickup", FormSection.PICKUP),
    DELIVERY("Delivery & service area", FormSection.DELIVERY),
    APPROVALS("Owner approvals", FormSection.APPROVALS),
    REVIEW("Review", null),
}

data class SetupUiState(
    val step: SetupStep = SetupStep.WELCOME,
    val form: OwnerForm = OwnerForm(),
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val locating: Boolean = false,
    val loaded: Boolean = false,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val ownerControl: OwnerControlUseCase,
    private val locationProvider: CurrentLocationProvider,
) : ViewModel() {
    val state = MutableStateFlow(SetupUiState())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _finished = Channel<Unit>(Channel.CONFLATED)
    val finished = _finished.receiveAsFlow()

    init {
        viewModelScope.launch {
            val current = settingsRepository.settings.first()
            state.update { it.copy(form = current.toForm(), loaded = true) }
        }
    }

    fun onFormChange(form: OwnerForm) = state.update { it.copy(form = form, errors = emptyMap()) }

    fun next() {
        val s = state.value
        val errors = s.step.section?.let { OwnerFormValidator.validate(s.form, setOf(it)) }.orEmpty()
        if (errors.isNotEmpty()) {
            state.update { it.copy(errors = errors) }
            return
        }
        val nextStep = SetupStep.entries.getOrNull(s.step.ordinal + 1) ?: return
        state.update { it.copy(step = nextStep, errors = emptyMap()) }
    }

    fun back() {
        val prev = SetupStep.entries.getOrNull(state.value.step.ordinal - 1) ?: return
        state.update { it.copy(step = prev, errors = emptyMap()) }
    }

    fun useCurrentLocation() = viewModelScope.launch {
        state.update { it.copy(locating = true) }
        val (form, message) = fillPickupFromLocation(locationProvider, state.value.form)
        state.update { it.copy(form = form, locating = false) }
        _messages.send(message)
    }

    fun finish() = viewModelScope.launch {
        val form = state.value.form
        val errors = OwnerFormValidator.validate(form)
        if (errors.isNotEmpty()) {
            _messages.send("Some details need attention. Please review previous steps.")
            return@launch
        }
        state.update { it.copy(saving = true) }
        val base = settingsRepository.settings.first()
        when (val r = ownerControl.completeSetup(form.applyTo(base))) {
            ActionResult.Success -> _finished.send(Unit)
            is ActionResult.Blocked -> _messages.send(r.message)
        }
        state.update { it.copy(saving = false) }
    }

    fun deferSetup() = viewModelScope.launch {
        ownerControl.deferSetup()
        _finished.send(Unit)
    }
}

@Composable
fun SetupScreen(onFinished: () -> Unit, onBack: (() -> Unit)?, vm: SetupViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.finished.collect { onFinished() } }
    val total = SetupStep.entries.size - 1
    SkScreen(
        title = "Kitchen setup",
        subtitle = "Step ${state.step.ordinal + 1} of ${total + 1} · ${state.step.title}",
        onBack = if (state.step != SetupStep.WELCOME) vm::back else onBack,
        messages = vm.messages,
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    when (state.step) {
                        SetupStep.WELCOME -> {
                            SecondaryButton("Set up later", vm::deferSetup, Modifier.weight(1f))
                            PrimaryButton("Start", vm::next, Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.ArrowForward)
                        }
                        SetupStep.REVIEW -> {
                            SecondaryButton("Back", vm::back, Modifier.weight(1f))
                            PrimaryButton("Finish setup", vm::finish, Modifier.weight(1.4f), loading = state.saving, icon = Icons.Default.Check)
                        }
                        else -> {
                            SecondaryButton("Back", vm::back, Modifier.weight(1f))
                            PrimaryButton("Continue", vm::next, Modifier.weight(1.4f), icon = Icons.AutoMirrored.Filled.ArrowForward)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LinearProgressIndicator(
                progress = { (state.step.ordinal + 1) / (total + 1).toFloat() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.screen),
            )
            AnimatedContent(
                targetState = state.step,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally { it / 4 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * dir } + fadeOut())
                },
                label = "setupStep",
            ) { step ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    when (step) {
                        SetupStep.WELCOME -> WelcomeStep()
                        SetupStep.BUSINESS -> {
                            StepIntro("Tell us about your kitchen. The address is used for deliveries and is never guessed.")
                            BusinessSection(state.form, state.errors, vm::onFormChange)
                        }
                        SetupStep.PICKUP -> {
                            StepIntro("Where should Porter riders pick up orders?")
                            PickupSection(state.form, state.errors, vm::onFormChange, state.locating, { vm.useCurrentLocation() })
                        }
                        SetupStep.DELIVERY -> {
                            StepIntro("Set the default delivery promise and the area you serve.")
                            DeliverySection(state.form, state.errors, vm::onFormChange)
                        }
                        SetupStep.APPROVALS -> {
                            StepIntro("Choose what needs your approval. Safe defaults are on.")
                            ApprovalsSection(state.form, state.errors, vm::onFormChange)
                        }
                        SetupStep.REVIEW -> ReviewStep(state.form)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIntro(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WelcomeStep() {
    Spacer(Modifier.height(Spacing.lg))
    com.sapnaskitchen.aiagent.coreui.components.SkLogoMark(80.dp)
    Text("Welcome to Sapna's Kitchen AI Agent", style = MaterialTheme.typography.headlineMedium)
    Text(
        "Set up your kitchen in a few steps. Everything is stored only on this phone.",
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SkCard {
        Text("Safe starting state", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.sm))
        StartRow("Kitchen", "NEEDS OWNER SETUP", StatusTone.Warning)
        StartRow("AI agent", "PAUSED", StatusTone.Warning)
        StartRow("Porter automation", "OFF", StatusTone.Neutral)
        StartRow("OpenAI · Maps · WhatsApp · Porter", "NOT CONFIGURED", StatusTone.Neutral)
    }
    InfoBanner(
        "No API keys are needed now. You can add them any time in Settings → API configuration.",
        StatusTone.Info,
    )
}

@Composable
private fun StartRow(label: String, value: String, tone: StatusTone) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        StatusPill(value, tone)
    }
}

@Composable
private fun ReviewStep(form: OwnerForm) {
    StepIntro("Check your details. You can change everything later in Settings.")
    SkCard {
        KeyValueRow("Business", form.businessName)
        KeyValueRow("Address", form.businessAddress)
        KeyValueRow("WhatsApp", form.businessWhatsApp)
        KeyValueRow("Operator", form.operatorNumber.ifBlank { "Not set" })
        KeyValueRow("Pickup", if (form.pickupSameAsBusiness) "Same as business" else form.pickupAddress)
        KeyValueRow("Coordinates", if (form.pickupLat.isBlank()) "Not set" else "${form.pickupLat}, ${form.pickupLng}")
        KeyValueRow("Delivery estimate", "${form.deliveryEstimateMinutes} min")
        KeyValueRow("Service radius", form.serviceRadiusKm.ifBlank { "Not set" }.let { if (it == "Not set") it else "$it km" })
        KeyValueRow("Approve every order", if (form.approveEveryOrder) "Yes" else "No")
    }
    InfoBanner(
        "After setup the kitchen will be CLOSED. Open it yourself from the dashboard when you are ready. AI stays PAUSED and Porter automation stays OFF.",
        StatusTone.Warning,
    )
}

// ------------------------------------------------------------------ Splash

@HiltViewModel
class SplashViewModel @Inject constructor(settingsRepository: SettingsRepository) : ViewModel() {
    /** null while loading; true → go to setup. */
    val needsSetup = MutableStateFlow<Boolean?>(null)

    init {
        viewModelScope.launch {
            val s: OwnerSettings = settingsRepository.settings.first()
            kotlinx.coroutines.delay(650) // brief brand moment; settings are already loaded
            needsSetup.value = !s.setupCompleted && !s.setupDeferred
        }
    }
}

@Composable
fun SplashScreen(onReady: (needsSetup: Boolean) -> Unit, vm: SplashViewModel = hiltViewModel()) {
    val needsSetup by vm.needsSetup.collectAsStateWithLifecycle()
    LaunchedEffect(needsSetup) { needsSetup?.let(onReady) }
    val b = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0.6f,
        androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 220f), label = "logo")
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f,
        androidx.compose.animation.core.tween(700), label = "fade")
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(b.hero)) {
        Icon(com.sapnaskitchen.aiagent.coreui.icons.SkIcons.Drumstick, null, tint = b.heroOn.copy(alpha = 0.06f),
            modifier = Modifier.size(420.dp).align(androidx.compose.ui.Alignment.BottomEnd)
                .graphicsLayer { translationX = 120f; translationY = 80f; rotationZ = -18f })
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(112.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(34.dp)).background(b.heroOn.copy(alpha = 0.14f)),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                Icon(com.sapnaskitchen.aiagent.coreui.icons.SkIcons.Drumstick, null, tint = b.heroOn, modifier = Modifier.size(68.dp))
            }
            Spacer(Modifier.height(Spacing.xl))
            Column(Modifier.graphicsLayer { this.alpha = alpha }, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text("Sapna's Kitchen", style = MaterialTheme.typography.displaySmall, color = b.heroOn)
                Spacer(Modifier.height(Spacing.xs))
                Text("HOMEMADE CHICKEN · AI KITCHEN", style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp), color = b.heroMuted)
            }
            Spacer(Modifier.height(Spacing.xxxl))
            LinearProgressIndicator(
                modifier = Modifier.padding(horizontal = 120.dp).fillMaxWidth().clip(CircleShape),
                color = b.heroOn,
                trackColor = b.heroOn.copy(alpha = 0.2f),
            )
        }
        Text("Ghar jaisa swaad, smartly served", style = MaterialTheme.typography.bodyMedium, color = b.heroMuted,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Spacing.xxl).graphicsLayer { this.alpha = alpha })
    }
}
