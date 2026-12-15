package com.sapnaskitchen.aiagent.features.kitchen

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
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.messaging.ChefOrderTicket
import com.sapnaskitchen.aiagent.core.format.formatMinutes
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.features.orders.OrderActions
import com.sapnaskitchen.aiagent.features.orders.OrderCard
import com.sapnaskitchen.aiagent.features.orders.PrimaryAction
import com.sapnaskitchen.aiagent.features.orders.primaryStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class KitchenUiState(
    val loading: Boolean = true,
    val kitchenStatus: KitchenStatus = KitchenStatus.NEEDS_OWNER_SETUP,
    val orders: List<Order> = emptyList(),
    val settings: OwnerSettings = OwnerSettings(),
)

@HiltViewModel
class KitchenViewModel @Inject constructor(
    repository: OrderRepository,
    settingsRepository: SettingsRepository,
    private val actions: OrderActions,
) : ViewModel() {
    val state = combine(settingsRepository.settings, repository.observeOrdersWithStatus(OrderStatus.kitchenQueue)) { s, orders ->
        KitchenUiState(false, s.kitchenStatus, orders, s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KitchenUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun advance(order: Order) = viewModelScope.launch { _messages.send(actions.advance(order)) }
}

@Composable
fun KitchenScreen(onBack: (() -> Unit)? = null, onOpenOrder: (Long) -> Unit, vm: KitchenViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    SkScreen(
        title = "Kitchen",
        onBack = onBack,
        subtitle = "Preparation queue",
        messages = vm.messages,
        actions = { StatusPill(state.kitchenStatus.label.uppercase(), state.kitchenStatus.tone(), Modifier.padding(end = Spacing.lg)) },
    ) { padding ->
        when {
            state.loading -> LoadingState(Modifier.padding(padding))
            state.orders.isEmpty() -> EmptyState(
                Icons.Default.SoupKitchen, "Kitchen queue is clear",
                "Confirmed orders show up here to prepare. Approve pending orders from the Orders tab.",
                Modifier.padding(padding),
            )
            else -> LazyColumn(
                Modifier.padding(padding),
                contentPadding = PaddingValues(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (state.kitchenStatus != KitchenStatus.OPEN) {
                    val statusMsg = if (state.kitchenStatus == KitchenStatus.NEEDS_OWNER_SETUP) {
                        "Kitchen setup is incomplete. Existing orders can still be completed."
                    } else {
                        "Kitchen is ${state.kitchenStatus.label.lowercase()}. Existing orders can still be completed."
                    }
                    item { InfoBanner(statusMsg, StatusTone.Warning) }
                }
                OrderStatus.kitchenQueue.forEach { status ->
                    val group = state.orders.filter { it.status == status }
                    if (group.isNotEmpty()) {
                        item(key = "h_$status") { SectionHeader("${status.label} · ${group.size}") }
                        items(group, key = { it.id }) { order ->
                            OrderCard(order, trailing = {
                                Row {
                                    Text(
                                        order.estimatedDeliveryAt?.let { "Est. delivery ≈ " + com.sapnaskitchen.aiagent.core.format.formatTime(it) }
                                            ?: "Estimate ≈ ${formatMinutes(order.estimatedDeliveryMinutes)} after confirmation",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                order.primaryStep()?.takeIf { it.action == PrimaryAction.TRANSITION || it.action == PrimaryAction.ADVANCE_TO_DELIVERY }?.let {
                                    PrimaryButton(it.label, { vm.advance(order) }, Modifier.fillMaxWidth().padding(top = Spacing.sm), icon = Icons.Default.Check)
                                }
                                if (order.status in OrderStatus.readyEligible && state.settings.operatorNumber.isNotBlank()) {
                                    Spacer(Modifier.height(Spacing.xs))
                                    SecondaryButton(
                                        "Send to Chef (${PhoneValidator.display(state.settings.operatorNumber)})",
                                        {
                                            val ticket = ChefOrderTicket.format(order, state.settings)
                                            ExternalApps.openWhatsAppChat(context, state.settings.operatorNumber, ticket)
                                        },
                                        Modifier.fillMaxWidth(),
                                        icon = Icons.Default.Chat,
                                    )
                                }
                            }) { onOpenOrder(order.id) }
                        }
                    }
                }
            }
        }
    }
}
