package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NewOrderForm(
    val name: String = "",
    val phone: String = "",
    val address: String = "",
    val deliveryFee: String = "",
    val notes: String = "",
    val quantities: Map<Long, Int> = emptyMap(),
)

data class NewOrderUiState(
    val form: NewOrderForm = NewOrderForm(),
    val menu: List<MenuItem> = emptyList(),
    val menuLoaded: Boolean = false,
    val errors: List<String> = emptyList(),
    val saving: Boolean = false,
) {
    val subtotalPaise: Long get() = menu.sumOf { (form.quantities[it.id] ?: 0) * it.pricePaise }
    val feePaise: Long get() = parseRupeesToPaise(form.deliveryFee) ?: 0
}

@HiltViewModel
class NewOrderViewModel @Inject constructor(
    menuRepository: MenuRepository,
    private val createOrder: CreateManualOrderUseCase,
) : ViewModel() {
    private val form = MutableStateFlow(NewOrderForm())
    private val meta = MutableStateFlow(Pair(emptyList<String>(), false))

    val state: StateFlow<NewOrderUiState> = combine(form, menuRepository.observeMenu(), meta) { f, menu, m ->
        NewOrderUiState(f, menu.filter { it.isAvailable }, true, m.first, m.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewOrderUiState())

    private val _created = Channel<Long>(Channel.BUFFERED)
    val created = _created.receiveAsFlow()

    fun update(transform: (NewOrderForm) -> NewOrderForm) = form.update(transform)

    fun changeQuantity(item: MenuItem, delta: Int) = form.update {
        val q = ((it.quantities[item.id] ?: 0) + delta).coerceIn(0, 99)
        it.copy(quantities = it.quantities + (item.id to q))
    }

    fun submit() = viewModelScope.launch {
        val s = state.value
        val feeInvalid = s.form.deliveryFee.isNotBlank() && parseRupeesToPaise(s.form.deliveryFee) == null
        if (feeInvalid) { meta.value = listOf("Delivery fee is not a valid amount") to false; return@launch }
        meta.value = emptyList<String>() to true
        val items = s.menu.mapNotNull { m ->
            val q = s.form.quantities[m.id] ?: 0
            if (q > 0) OrderItem(menuItemId = m.id, name = m.name, unitPricePaise = m.pricePaise, quantity = q) else null
        }
        val request = NewOrderRequest(s.form.name, s.form.phone, s.form.address, items, s.feePaise, s.form.notes)
        when (val r = createOrder(request)) {
            is CreateManualOrderUseCase.Result.Created -> { meta.value = emptyList<String>() to false; _created.send(r.orderId) }
            is CreateManualOrderUseCase.Result.Invalid -> meta.value = r.errors to false
        }
    }
}

@Composable
fun NewOrderScreen(onBack: () -> Unit, onCreated: (Long) -> Unit, onOpenMenu: () -> Unit, vm: NewOrderViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.created.collect(onCreated) }
    SkScreen(
        title = "New manual order",
        onBack = onBack,
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Spacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Total", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatRupees(state.subtotalPaise + state.feePaise), style = MaterialTheme.typography.titleLarge)
                    }
                    PrimaryButton("Create order", vm::submit, loading = state.saving, icon = Icons.Default.Check,
                        enabled = state.subtotalPaise > 0)
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (state.errors.isNotEmpty()) {
                InfoBanner(state.errors.joinToString("\n"), StatusTone.Danger)
            }
            SectionHeader("Customer")
            SkTextField(state.form.name, { v -> vm.update { it.copy(name = v) } }, "Customer name", leadingIcon = Icons.Default.Person)
            SkTextField(state.form.phone, { v -> vm.update { it.copy(phone = v) } }, "Mobile number", keyboardType = KeyboardType.Phone, leadingIcon = Icons.Default.Phone)
            SkTextField(state.form.address, { v -> vm.update { it.copy(address = v) } }, "Delivery address", singleLine = false, minLines = 2, leadingIcon = Icons.Default.Place)
            SectionHeader("Items")
            if (state.menuLoaded && state.menu.isEmpty()) {
                EmptyState(Icons.Default.RestaurantMenu, "No available menu items",
                    "Add dishes in Menu management (or mark them available) to build an order.",
                    actionLabel = "Open menu", onAction = onOpenMenu)
            }
            state.menu.groupBy { it.category.ifBlank { "Other" } }.forEach { (category, items) ->
                Text(category, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Spacing.sm))
                items.forEach { item ->
                    QuantityRow(item, state.form.quantities[item.id] ?: 0, { vm.changeQuantity(item, -1) }, { vm.changeQuantity(item, 1) })
                }
            }
            SectionHeader("Extras")
            SkTextField(state.form.deliveryFee, { v -> vm.update { it.copy(deliveryFee = v) } }, "Delivery fee charged to customer", keyboardType = KeyboardType.Decimal, prefix = "₹", supporting = "Optional")
            SkTextField(state.form.notes, { v -> vm.update { it.copy(notes = v) } }, "Notes for kitchen", singleLine = false, minLines = 2)
        }
    }
}

@Composable
private fun QuantityRow(item: MenuItem, quantity: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    SkCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                Text("${formatRupees(item.pricePaise)} · ${if (item.isVeg) "Veg" else "Non-veg"}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onClick = onMinus, enabled = quantity > 0) { Icon(Icons.Default.Remove, "Remove one ${item.name}") }
            Text(quantity.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 32.dp))
            FilledTonalIconButton(onClick = onPlus) { Icon(Icons.Default.Add, "Add one ${item.name}") }
        }
    }
    Spacer(Modifier.width(0.dp))
}
