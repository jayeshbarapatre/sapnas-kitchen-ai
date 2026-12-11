package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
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
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.paiseToInput
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.CustomerAddress
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderEdit
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.repository.CustomerRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.EditOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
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
    val addressId: Long? = null,
    val latitude: String = "",
    val longitude: String = "",
    val deliveryFee: String = "",
    val notes: String = "",
    val quantities: Map<Long, Int> = emptyMap(),
    val customerConfirmed: Boolean = false,
    val priorityRequested: Boolean = false,
    val priorityNote: String = "",
)

data class FormMeta(
    val errors: List<String> = emptyList(),
    val saving: Boolean = false,
    val savedAddresses: List<CustomerAddress> = emptyList(),
    /** Possible duplicate detected: order number of the existing order. */
    val duplicateOf: String? = null,
    val loadingEdit: Boolean = false,
)

data class NewOrderUiState(
    val form: NewOrderForm = NewOrderForm(),
    val menu: List<MenuItem> = emptyList(),
    val menuLoaded: Boolean = false,
    val meta: FormMeta = FormMeta(),
    val editing: Boolean = false,
) {
    val errors: List<String> get() = meta.errors
    val saving: Boolean get() = meta.saving
    val subtotalPaise: Long get() = menu.sumOf { (form.quantities[it.id] ?: 0) * it.pricePaise }
    val feePaise: Long get() = parseRupeesToPaise(form.deliveryFee) ?: 0
}

@HiltViewModel
class NewOrderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    menuRepository: MenuRepository,
    private val orders: OrderRepository,
    private val customers: CustomerRepository,
    private val createOrder: CreateManualOrderUseCase,
    private val editOrder: EditOrderUseCase,
) : ViewModel() {
    /** Present when opened through Route.EditOrder. */
    private val editOrderId: Long? = savedStateHandle.get<Long>("orderId")
    private val form = MutableStateFlow(NewOrderForm())
    private val meta = MutableStateFlow(FormMeta(loadingEdit = editOrderId != null))

    val state: StateFlow<NewOrderUiState> = combine(form, menuRepository.observeMenu(), meta) { f, menu, m ->
        // Only orderable dishes are offered. When editing, dishes already in the order stay visible so they can be removed.
        val visible = menu.filter { it.isOrderable || (editOrderId != null && (f.quantities[it.id] ?: 0) > 0) }
        NewOrderUiState(f, visible, true, m, editOrderId != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewOrderUiState(editing = editOrderId != null))

    private val _created = Channel<Long>(Channel.BUFFERED)
    val created = _created.receiveAsFlow()

    init {
        if (editOrderId != null) viewModelScope.launch {
            val o = orders.getOrder(editOrderId)
            if (o == null) { meta.value = FormMeta(errors = listOf("Order not found")); return@launch }
            form.value = NewOrderForm(
                name = o.customerName, phone = PhoneValidator.display(o.customerPhone), address = o.deliveryAddress,
                addressId = o.dropAddressId, latitude = o.dropLatitude?.toString().orEmpty(), longitude = o.dropLongitude?.toString().orEmpty(),
                deliveryFee = if (o.deliveryFeePaise > 0) paiseToInput(o.deliveryFeePaise) else "", notes = o.notes,
                quantities = o.items.filter { it.menuItemId != null }.associate { it.menuItemId!! to it.quantity },
                priorityRequested = o.priorityRequested, priorityNote = o.priorityNote,
            )
            meta.value = FormMeta()
        }
    }

    fun update(transform: (NewOrderForm) -> NewOrderForm) = form.update(transform)

    fun changePhone(value: String) {
        form.update { it.copy(phone = value, addressId = null) }
        val normalized = PhoneValidator.normalizeIndianMobile(value)
        viewModelScope.launch {
            // Only this customer's own saved addresses are offered.
            val customer = normalized?.let { customers.findByPhone(it) }
            meta.update { it.copy(savedAddresses = customer?.addresses.orEmpty()) }
            if (customer != null) form.update { f ->
                if (f.name.isBlank()) f.copy(name = customer.name) else f
            }
        }
    }

    fun pickAddress(address: CustomerAddress) = form.update {
        it.copy(
            address = address.address, addressId = address.id,
            latitude = address.latitude?.toString().orEmpty(), longitude = address.longitude?.toString().orEmpty(),
        )
    }

    fun changeQuantity(item: MenuItem, delta: Int) = form.update {
        val q = ((it.quantities[item.id] ?: 0) + delta).coerceIn(0, 50)
        it.copy(quantities = it.quantities + (item.id to q))
    }

    fun dismissDuplicate() = meta.update { it.copy(duplicateOf = null) }

    fun submit(allowDuplicate: Boolean = false) = viewModelScope.launch {
        val s = state.value
        val errors = buildList {
            if (s.form.deliveryFee.isNotBlank() && parseRupeesToPaise(s.form.deliveryFee) == null) add("Delivery fee is not a valid amount")
            if (coordinates(s.form) == null) add("Enter both latitude and longitude (valid values), or leave both empty")
        }
        if (errors.isNotEmpty()) { meta.update { it.copy(errors = errors) }; return@launch }
        val (lat, lng) = coordinates(s.form)!!
        meta.update { it.copy(errors = emptyList(), saving = true, duplicateOf = null) }
        val items = s.menu.mapNotNull { m ->
            val q = s.form.quantities[m.id] ?: 0
            if (q > 0) OrderItem(menuItemId = m.id, name = m.name, unitPricePaise = m.pricePaise, quantity = q) else null
        }
        if (editOrderId != null) {
            val r = editOrder(
                editOrderId,
                OrderEdit(s.form.name, s.form.address, items, s.feePaise, s.form.notes, s.form.priorityRequested, s.form.priorityNote, lat, lng),
            )
            when (r) {
                ActionResult.Success -> { meta.update { it.copy(saving = false) }; _created.send(editOrderId) }
                is ActionResult.Blocked -> meta.update { it.copy(saving = false, errors = r.reasons) }
            }
            return@launch
        }
        val request = NewOrderRequest(
            customerName = s.form.name, customerPhone = s.form.phone, deliveryAddress = s.form.address, items = items,
            deliveryFeePaise = s.feePaise, notes = s.form.notes, customerConfirmed = s.form.customerConfirmed,
            priorityRequested = s.form.priorityRequested, priorityNote = s.form.priorityNote,
            dropLatitude = lat, dropLongitude = lng, dropAddressId = s.form.addressId, allowPossibleDuplicate = allowDuplicate,
        )
        when (val r = createOrder(request)) {
            is CreateManualOrderUseCase.Result.Created -> { meta.update { it.copy(saving = false) }; _created.send(r.orderId) }
            is CreateManualOrderUseCase.Result.Invalid -> meta.update { it.copy(saving = false, errors = r.errors) }
            is CreateManualOrderUseCase.Result.Duplicate -> meta.update { it.copy(saving = false, duplicateOf = r.orderNumber) }
        }
    }

    /** Null when invalid; (null, null) when both empty. */
    private fun coordinates(f: NewOrderForm): Pair<Double?, Double?>? {
        if (f.latitude.isBlank() && f.longitude.isBlank()) return null to null
        val lat = f.latitude.trim().toDoubleOrNull()
        val lng = f.longitude.trim().toDoubleOrNull()
        return if (LocationRules.isValidCoordinate(lat, lng)) lat to lng else null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewOrderScreen(onBack: () -> Unit, onCreated: (Long) -> Unit, onOpenMenu: () -> Unit, vm: NewOrderViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.created.collect(onCreated) }
    SkScreen(
        title = if (state.editing) "Edit order" else "New manual order",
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
                    PrimaryButton(if (state.editing) "Save changes" else "Create order", { vm.submit() }, loading = state.saving,
                        icon = Icons.Default.Check, enabled = state.subtotalPaise > 0)
                }
            }
        },
    ) { padding ->
        if (state.meta.loadingEdit) { LoadingState(Modifier.padding(padding)); return@SkScreen }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (state.errors.isNotEmpty()) InfoBanner(state.errors.joinToString("\n"), StatusTone.Danger)
            if (state.editing) {
                InfoBanner("Prices are taken from the current menu. After saving, the customer must confirm the changed order again.", StatusTone.Info)
            }
            SectionHeader("Customer")
            SkTextField(state.form.name, { v -> vm.update { it.copy(name = v) } }, "Customer name", leadingIcon = Icons.Default.Person)
            SkTextField(state.form.phone, vm::changePhone, "Mobile number", keyboardType = KeyboardType.Phone,
                leadingIcon = Icons.Default.Phone, enabled = !state.editing)
            if (state.meta.savedAddresses.isNotEmpty() && !state.editing) {
                Text("Saved addresses for this customer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    state.meta.savedAddresses.forEach { a ->
                        FilterChip(selected = state.form.addressId == a.id, onClick = { vm.pickAddress(a) },
                            label = { Text(a.label) }, leadingIcon = { Icon(Icons.Default.Home, null) })
                    }
                }
            }
            SkTextField(state.form.address, { v -> vm.update { it.copy(address = v, addressId = it.addressId) } }, "Delivery (drop) address",
                singleLine = false, minLines = 2, leadingIcon = Icons.Default.Place)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SkTextField(state.form.latitude, { v -> vm.update { it.copy(latitude = v) } }, "Drop latitude",
                    keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f), supporting = "Optional")
                SkTextField(state.form.longitude, { v -> vm.update { it.copy(longitude = v) } }, "Drop longitude",
                    keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f), supporting = "Optional")
            }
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
            SkTextField(state.form.deliveryFee, { v -> vm.update { it.copy(deliveryFee = v) } }, "Delivery fee charged to customer",
                keyboardType = KeyboardType.Decimal, prefix = "₹", supporting = "Optional")
            SkTextField(state.form.notes, { v -> vm.update { it.copy(notes = v) } }, "Special instructions for kitchen", singleLine = false, minLines = 2)
            SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                ToggleRow("Customer asked for earlier delivery", state.form.priorityRequested, { v -> vm.update { it.copy(priorityRequested = v) } },
                    subtitle = "Marked PRIORITY_REQUESTED. It is a request only — never promised.")
                if (state.form.priorityRequested) {
                    SkTextField(state.form.priorityNote, { v -> vm.update { it.copy(priorityNote = v) } }, "What did they ask for?",
                        modifier = Modifier.padding(horizontal = Spacing.sm))
                }
            }
            if (!state.editing) {
                SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                    ToggleRow("Customer has confirmed this order", state.form.customerConfirmed, { v -> vm.update { it.copy(customerConfirmed = v) } },
                        subtitle = "Items, total and drop address were read back and the customer said yes. " +
                            "If off, the order waits for their confirmation.")
                }
            }
        }
    }
    state.meta.duplicateOf?.let { number ->
        ConfirmDialog(
            "Possible duplicate",
            "$number has the same items for this number and is still active. Create another order anyway?",
            "Create anyway", { vm.submit(allowDuplicate = true) }, vm::dismissDuplicate, dismissLabel = "Don't create",
        )
    }
}

@Composable
private fun QuantityRow(item: MenuItem, quantity: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    SkCard(contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                val availability = when {
                    item.isArchived -> " · Archived"
                    !item.isAvailable -> " · Unavailable"
                    else -> ""
                }
                Text("${formatRupees(item.pricePaise)} · ${if (item.isVeg) "Veg" else "Non-veg"}$availability",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalIconButton(onClick = onMinus, enabled = quantity > 0) { Icon(Icons.Default.Remove, "Remove one ${item.name}") }
            Text(quantity.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 32.dp))
            FilledTonalIconButton(onClick = onPlus, enabled = item.isOrderable) { Icon(Icons.Default.Add, "Add one ${item.name}") }
        }
    }
}
