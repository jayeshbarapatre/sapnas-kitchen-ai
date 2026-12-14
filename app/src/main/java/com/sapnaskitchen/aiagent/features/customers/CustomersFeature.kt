package com.sapnaskitchen.aiagent.features.customers

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.app.navigation.Route
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.TextValidator
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Customer
import com.sapnaskitchen.aiagent.domain.model.CustomerAddress
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CustomerRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
import com.sapnaskitchen.aiagent.features.orders.LoadState
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// ------------------------------------------------------------------ List

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CustomersViewModel @Inject constructor(repository: CustomerRepository) : ViewModel() {
    val query = MutableStateFlow("")
    val state = query.flatMapLatest { q -> repository.observeCustomers(q).map { LoadState.Ready(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)
}

@Composable
fun CustomersScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, vm: CustomersViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    SkScreen(title = "Customers", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            SkSearchField(query, { vm.query.value = it }, "Search name or number")
            when (val s = state) {
                LoadState.Loading, LoadState.Missing -> LoadingState()
                is LoadState.Ready -> when {
                    s.value.isEmpty() && query.isBlank() -> EmptyState(com.sapnaskitchen.aiagent.coreui.icons.SkIcons.Users, "No customers yet",
                        "Customers are saved automatically when you create an order for them.")
                    s.value.isEmpty() -> EmptyState(Icons.Default.SearchOff, "No match", "Try another name or number.")
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm), contentPadding = PaddingValues(vertical = Spacing.sm)) {
                        items(s.value, key = { it.id }) { c ->
                            SkCard(onClick = { onOpen(c.id) }, contentPadding = PaddingValues(Spacing.md)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    com.sapnaskitchen.aiagent.coreui.components.Avatar(c.name.ifBlank { "#" }, 48.dp)
                                    Spacer(Modifier.padding(start = Spacing.md))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name.ifBlank { "Unnamed" }, style = MaterialTheme.typography.titleSmall)
                                        Text(PhoneValidator.display(c.phone), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        c.defaultAddress?.let { Text(it.address, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                    }
                                    StatusPill("${c.orderCount} order${if (c.orderCount == 1) "" else "s"}", StatusTone.Neutral)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Detail

data class CustomerDetailUi(val customer: Customer, val orders: List<Order>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CustomerDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val customers: CustomerRepository,
    orders: OrderRepository,
    private val conversations: ConversationRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<Route.CustomerDetail>().customerId

    val state = customers.observeCustomer(id).flatMapLatest { c ->
        if (c == null) flowOf(LoadState.Missing)
        else orders.observeOrdersForPhone(c.phone).map { LoadState.Ready(CustomerDetailUi(c, it)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _openChat = Channel<Long>(Channel.BUFFERED)
    val openChat = _openChat.receiveAsFlow()

    fun saveProfile(name: String, notes: String, onDone: () -> Unit) = viewModelScope.launch {
        TextValidator.required(name, "Name").error?.let { _messages.send(it); return@launch }
        customers.updateProfile(id, name, notes)
        audit.log(AuditCategory.CUSTOMER, "Customer profile updated")
        onDone()
    }

    fun saveAddress(address: CustomerAddress, onDone: () -> Unit) = viewModelScope.launch {
        TextValidator.address(address.address).error?.let { _messages.send(it); return@launch }
        if ((address.latitude == null) != (address.longitude == null) ||
            (address.latitude != null && !LocationRules.isValidCoordinate(address.latitude, address.longitude))
        ) { _messages.send("Enter both latitude and longitude (valid values), or leave both empty"); return@launch }
        customers.saveAddress(address.copy(customerId = id))
        audit.log(AuditCategory.CUSTOMER, if (address.id == 0L) "Customer address added" else "Customer address updated")
        onDone()
    }

    fun deleteAddress(address: CustomerAddress) = viewModelScope.launch {
        customers.deleteAddress(address.id)
        audit.log(AuditCategory.CUSTOMER, "Customer address removed")
        _messages.send("Address removed. Past orders keep the address they were delivered to.")
    }

    fun openChat() = viewModelScope.launch {
        val c = (state.value as? LoadState.Ready)?.value?.customer ?: return@launch
        _openChat.send(conversations.findOrCreate(c.phone, c.name))
    }
}

@Composable
fun CustomerDetailScreen(
    onBack: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    onOpenChat: (Long) -> Unit,
    vm: CustomerDetailViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editingProfile by rememberSaveable { mutableStateOf(false) }
    var editingAddress by remember { mutableStateOf<CustomerAddress?>(null) }
    var deleting by remember { mutableStateOf<CustomerAddress?>(null) }
    LaunchedEffect(Unit) { vm.openChat.collect(onOpenChat) }
    val ui = (state as? LoadState.Ready)?.value
    SkScreen(title = ui?.customer?.name?.ifBlank { "Customer" } ?: "Customer",
        subtitle = ui?.customer?.phone?.let(PhoneValidator::display), onBack = onBack, messages = vm.messages,
        actions = { if (ui != null) IconButton(onClick = { editingProfile = true }) { Icon(Icons.Default.Edit, "Edit customer") } },
    ) { padding ->
        when (state) {
            LoadState.Loading -> LoadingState(Modifier.padding(padding))
            LoadState.Missing -> EmptyState(Icons.Default.SearchOff, "Customer not found", "", Modifier.padding(padding))
            is LoadState.Ready -> {
                val c = ui!!.customer
                LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    item {
                        val delivered = ui.orders.filter { it.status == com.sapnaskitchen.aiagent.domain.model.OrderStatus.DELIVERED }
                        val tk = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens
                        com.sapnaskitchen.aiagent.coreui.components.HeroCard {
                            Text("Total spend (delivered orders)", style = MaterialTheme.typography.labelMedium, color = tk.heroMuted)
                            com.sapnaskitchen.aiagent.coreui.components.AnimatedNumber(delivered.sumOf { it.totalPaise }, { formatRupees(it) },
                                MaterialTheme.typography.displaySmall, color = tk.heroOn)
                            Text("${ui.orders.size} order${if (ui.orders.size == 1) "" else "s"} · ${delivered.size} delivered" +
                                (ui.orders.maxOfOrNull { it.createdAt }?.let { " · last ${formatRelative(it)}" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium, color = tk.heroMuted)
                        }
                    }
                    item {
                        SkCard {
                            if (c.notes.isNotBlank()) { Text(c.notes, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(Spacing.sm)) }
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                SecondaryButton("Call", { ExternalApps.dial(context, c.phone) }, Modifier.weight(1f), icon = Icons.Default.Call)
                                SecondaryButton("Chat", vm::openChat, Modifier.weight(1f), icon = Icons.Default.Chat)
                            }
                        }
                    }
                    item {
                        SectionHeader("Drop addresses · ${c.addresses.size}", action = {
                            IconButton(onClick = { editingAddress = CustomerAddress(customerId = c.id, label = "", address = "") }) {
                                Icon(Icons.Default.Add, "Add address")
                            }
                        })
                    }
                    if (c.addresses.isEmpty()) item { InfoBanner("No saved addresses. They are added when orders are created.", StatusTone.Info) }
                    items(c.addresses, key = { "a${it.id}" }) { a ->
                        SkCard(onClick = { editingAddress = a }, contentPadding = PaddingValues(Spacing.md)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                                        Text(a.label, style = MaterialTheme.typography.titleSmall)
                                        if (a.isDefault) StatusPill("Default", StatusTone.Info)
                                    }
                                    Text(a.address, style = MaterialTheme.typography.bodySmall)
                                    Text(if (a.hasCoordinates) "%.5f, %.5f".format(a.latitude, a.longitude) else "No coordinates",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { deleting = a }) { Icon(Icons.Default.Delete, "Remove address ${a.label}") }
                            }
                        }
                    }
                    item { SectionHeader("Orders · ${ui.orders.size}") }
                    if (ui.orders.isEmpty()) item { Text("No orders yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(ui.orders, key = { "o${it.id}" }) { o ->
                        SkCard(onClick = { onOpenOrder(o.id) }, contentPadding = PaddingValues(Spacing.md)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(o.orderNumber, style = MaterialTheme.typography.titleSmall)
                                    Text("${formatRupees(o.totalPaise)} · ${formatRelative(o.createdAt)}", style = MaterialTheme.typography.bodySmall)
                                }
                                StatusPill(o.status.label, o.status.tone())
                            }
                        }
                    }
                }
                if (editingProfile) ProfileSheet(c, { editingProfile = false }) { n, notes -> vm.saveProfile(n, notes) { editingProfile = false } }
                editingAddress?.let { a -> AddressSheet(a, { editingAddress = null }) { vm.saveAddress(it) { editingAddress = null } } }
                deleting?.let { a ->
                    ConfirmDialog("Remove ${a.label}?", "Past orders keep the address they were delivered to.", "Remove",
                        { vm.deleteAddress(a) }, { deleting = null }, destructive = true)
                }
            }
        }
    }
}

@Composable
private fun ProfileSheet(c: Customer, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(c.name) }
    var notes by rememberSaveable { mutableStateOf(c.notes) }
    SkBottomSheet(onDismiss, "Edit customer") {
        SkTextField(name, { name = it }, "Name")
        SkTextField(notes, { notes = it }, "Private notes (stay on this phone)", singleLine = false, minLines = 2)
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save", { onSave(name, notes) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun AddressSheet(a: CustomerAddress, onDismiss: () -> Unit, onSave: (CustomerAddress) -> Unit) {
    var label by rememberSaveable { mutableStateOf(a.label) }
    var address by rememberSaveable { mutableStateOf(a.address) }
    var lat by rememberSaveable { mutableStateOf(a.latitude?.toString().orEmpty()) }
    var lng by rememberSaveable { mutableStateOf(a.longitude?.toString().orEmpty()) }
    var isDefault by rememberSaveable { mutableStateOf(a.isDefault) }
    SkBottomSheet(onDismiss, if (a.id == 0L) "Add address" else "Edit address") {
        SkTextField(label, { label = it }, "Label", placeholder = "Home, Office…")
        SkTextField(address, { address = it }, "Full address", singleLine = false, minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkTextField(lat, { lat = it }, "Latitude", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f), supporting = "Optional")
            SkTextField(lng, { lng = it }, "Longitude", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f), supporting = "Optional")
        }
        ToggleRow("Default address", isDefault, { isDefault = it })
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save", {
            onSave(a.copy(label = label, address = address, latitude = lat.trim().toDoubleOrNull(), longitude = lng.trim().toDoubleOrNull(), isDefault = isDefault))
        }, Modifier.fillMaxWidth())
    }
}
