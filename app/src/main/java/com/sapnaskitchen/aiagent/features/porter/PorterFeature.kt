package com.sapnaskitchen.aiagent.features.porter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.features.orders.BookingSheet
import com.sapnaskitchen.aiagent.features.orders.OrderActions
import com.sapnaskitchen.aiagent.features.orders.OrderCard
import com.sapnaskitchen.aiagent.features.orders.PrimaryAction
import com.sapnaskitchen.aiagent.features.orders.primaryStep
import com.sapnaskitchen.aiagent.integrations.ExternalApps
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

data class PorterUiState(
    val loading: Boolean = true,
    val settings: OwnerSettings = OwnerSettings(),
    val health: IntegrationHealth? = null,
    val orders: List<Order> = emptyList(),
)

@HiltViewModel
class PorterViewModel @Inject constructor(
    repository: OrderRepository,
    settingsRepository: SettingsRepository,
    observeHealth: ObserveIntegrationHealthUseCase,
    private val actions: OrderActions,
    private val ownerControl: OwnerControlUseCase,
) : ViewModel() {
    val state = combine(
        settingsRepository.settings,
        observeHealth(),
        repository.observeOrdersWithStatus(OrderStatus.deliveryQueue),
    ) { s, h, o -> PorterUiState(false, s, h.firstOrNull { it.type == IntegrationType.PORTER }, o) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PorterUiState())

    private val _blocked = MutableStateFlow<ActionResult.Blocked?>(null)
    val blocked = _blocked.asStateFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setAutomation(enable: Boolean) = viewModelScope.launch {
        when (val r = ownerControl.setPorterAutomation(enable)) {
            ActionResult.Success -> _messages.send("Auto Porter booking ${if (enable) "ON" else "OFF"}")
            is ActionResult.Blocked -> _blocked.value = r
        }
    }

    fun dismissBlocked() { _blocked.value = null }

    fun advance(order: Order) = viewModelScope.launch { _messages.send(actions.advance(order)) }

    fun saveBooking(
        orderId: Long, ref: String, driver: String, phone: String, fare: String,
        payment: com.sapnaskitchen.aiagent.domain.model.DeliveryPaymentMode, tracking: String, onDone: () -> Unit,
    ) = viewModelScope.launch {
        when (val r = actions.recordBooking(orderId, ref, driver, phone, fare, payment, tracking)) {
            ActionResult.Success -> { _messages.send("Booking details saved"); onDone() }
            is ActionResult.Blocked -> _messages.send(r.message)
        }
    }
}

@Composable
fun PorterScreen(onBack: (() -> Unit)?, onOpenOrder: (Long) -> Unit, onOpenPorterConfig: () -> Unit, vm: PorterViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var bookingFor by rememberSaveable { mutableStateOf<Long?>(null) }
    SkScreen(title = "Porter deliveries", onBack = onBack, messages = vm.messages) { padding ->
        if (state.loading) {
            LoadingState(Modifier.padding(padding)); return@SkScreen
        }
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            item {
                SkCard {
                    Row {
                        Text("Porter integration", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        state.health?.let { StatusPill(it.state.label, it.state.tone()) }
                    }
                    Spacer(Modifier.height(Spacing.xs))
                    ToggleRow(
                        title = "Auto-book Porter on Chef READY",
                        checked = state.settings.porterAutomationEnabled,
                        onCheckedChange = vm::setAutomation,
                        subtitle = if (state.settings.operatorNumber.isNotBlank()) {
                            "When ${PhoneValidator.display(state.settings.operatorNumber)} replies READY on ${PhoneValidator.display(state.settings.businessWhatsAppNumber)}, book Porter automatically."
                        } else {
                            "Book Porter automatically when the chef marks an order READY."
                        },
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        "Pickup: " + state.settings.effectivePickupAddress.ifBlank { "Not set — add it in Business profile" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Porter contact: " + state.settings.effectivePorterContact.ifBlank { "Not set" }
                            .let { if (it == "Not set") it else PhoneValidator.display(it) },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.settings.googleMapsUrl.isNotBlank()) {
                        TextButton(onClick = { ExternalApps.openUrl(context, state.settings.googleMapsUrl) }) {
                            Text("Open pickup in Google Maps")
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        PrimaryButton("Open Porter", { ExternalApps.openPorter(context) }, Modifier.weight(1f), icon = Icons.Default.OpenInNew)
                        SecondaryButton("Configure", onOpenPorterConfig, Modifier.weight(1f))
                    }
                }
            }
            item { SectionHeader("Ready, booking & on the way · ${state.orders.size}") }
            if (state.orders.isEmpty()) {
                item {
                    EmptyState(Icons.Default.LocalShipping, "No deliveries waiting",
                        "Orders marked ready in the Kitchen appear here so you can book a Porter rider.")
                }
            }
            items(state.orders, key = { it.id }) { order ->
                OrderCard(order, trailing = {
                    Row {
                        Text("Porter", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        val ds = order.delivery?.status
                        StatusPill(ds?.label ?: "Not booked", ds?.tone() ?: StatusTone.Neutral)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    if (order.priorityRequested) {
                        StatusPill("PRIORITY_REQUESTED", StatusTone.Warning)
                        Spacer(Modifier.height(Spacing.xs))
                    }
                    val step = order.primaryStep()
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        when (step?.action) {
                            PrimaryAction.RECORD_BOOKING ->
                                PrimaryButton(step.label, { bookingFor = order.id }, Modifier.weight(1f), icon = Icons.Default.EditNote)
                            PrimaryAction.TRANSITION, PrimaryAction.ADVANCE_TO_DELIVERY -> {
                                val compactPadding = PaddingValues(horizontal = Spacing.sm)
                                if (order.status == OrderStatus.BOOKED) {
                                    SecondaryButton("Edit booking", { bookingFor = order.id }, Modifier.weight(1f), contentPadding = compactPadding)
                                    PrimaryButton(step.label, { vm.advance(order) }, Modifier.weight(1f), contentPadding = compactPadding)
                                } else {
                                    PrimaryButton(step.label, { vm.advance(order) }, Modifier.weight(1f), icon = Icons.Default.Check, contentPadding = compactPadding)
                                }
                            }
                            else -> SecondaryButton("Open order", { onOpenOrder(order.id) }, Modifier.weight(1f))
                        }
                    }
                }) { onOpenOrder(order.id) }
            }
        }
        bookingFor?.let { id ->
            state.orders.firstOrNull { it.id == id }?.let { order ->
                BookingSheet(order, onDismiss = { bookingFor = null }) { ref, driver, phone, fare, payment, tracking ->
                    vm.saveBooking(id, ref, driver, phone, fare, payment, tracking) { bookingFor = null }
                }
            }
        }
        val blocked by vm.blocked.collectAsStateWithLifecycle()
        blocked?.let { b ->
            AlertDialog(
                onDismissRequest = vm::dismissBlocked,
                title = { Text("Cannot turn on Auto Porter yet") },
                text = { Text(b.reasons.joinToString("\n") { "• $it" }) },
                confirmButton = { TextButton(onClick = { vm.dismissBlocked(); onOpenPorterConfig() }) { Text("Configure Porter") } },
                dismissButton = { TextButton(onClick = vm::dismissBlocked) { Text("Close") } },
            )
        }
    }
}
