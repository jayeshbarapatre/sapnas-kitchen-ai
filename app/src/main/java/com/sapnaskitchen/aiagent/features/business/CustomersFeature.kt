package com.sapnaskitchen.aiagent.features.business

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessValidationException
import com.sapnaskitchen.aiagent.data.business.CustomerView
import com.sapnaskitchen.aiagent.data.business.OrderDraft
import com.sapnaskitchen.aiagent.data.business.OrderView
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CustomerSort(val label: String) { RECENT("Recent"), SPEND("Top spend"), ORDERS("Most orders"), DUE("Balance due"), NAME("A–Z") }
enum class CustomerFilter(val label: String) { ALL("All"), REPEAT("Repeat"), ONE("One order"), DUE("Has balance") }

data class CustomersState(val list: List<CustomerView>, val total: Int, val repeat: Int, val duePaise: Long)

@HiltViewModel
class CustomersViewModel @Inject constructor(private val repo: BusinessRepository) : ViewModel() {
    val query = MutableStateFlow("")
    val sort = MutableStateFlow(CustomerSort.RECENT)
    val filter = MutableStateFlow(CustomerFilter.ALL)
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    val state = combine(repo.live, query, sort, filter) { snap, q, s, f ->
        snap ?: return@combine null
        val all = snap.customers
        val qq = q.trim().lowercase()
        val digits = qq.filter { it.isDigit() }
        val list = all.filter { c ->
            (qq.isEmpty() || c.name.lowercase().contains(qq) || c.area.lowercase().contains(qq) || (digits.length >= 3 && c.phone.contains(digits))) &&
                when (f) {
                    CustomerFilter.ALL -> true
                    CustomerFilter.REPEAT -> c.isRepeat
                    CustomerFilter.ONE -> c.totalOrders == 1
                    CustomerFilter.DUE -> c.pendingBalancePaise > 0
                }
        }.let { l ->
            when (s) {
                CustomerSort.RECENT -> l.sortedByDescending { it.lastOrderAt ?: it.createdAt }
                CustomerSort.SPEND -> l.sortedByDescending { it.totalSpentPaise }
                CustomerSort.ORDERS -> l.sortedByDescending { it.totalOrders }
                CustomerSort.DUE -> l.sortedByDescending { it.pendingBalancePaise }
                CustomerSort.NAME -> l.sortedBy { it.name.lowercase() }
            }
        }
        CustomersState(list, all.size, all.count { it.isRepeat }, all.sumOf { it.pendingBalancePaise })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun findDuplicate(rawPhone: String): CustomerView? {
        val norm = BusinessRepository.normalizePhone(rawPhone) ?: return null
        return state.value?.list?.firstOrNull { it.phone == norm }
    }

    fun addCustomer(name: String, phone: String, area: String, address: String, notes: String, onCreated: (Long) -> Unit) = viewModelScope.launch {
        try {
            val id = repo.createCustomer(name, phone, area, address, notes)
            msg.send("Customer added")
            onCreated(id)
        } catch (e: BusinessValidationException) {
            msg.send(e.errors.joinToString(" "))
        }
    }
}

@Composable
fun BizCustomersScreen(onOpenCustomer: (Long) -> Unit, vm: CustomersViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    BizScaffold(
        title = "Customers",
        subtitle = st?.let { "${it.total} customers · ${it.repeat} repeat" + if (it.duePaise > 0) " · due ${rupees(it.duePaise)}" else "" },
        messages = vm.messages,
        floating = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Customer") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Column(Modifier.padding(horizontal = Biz.pad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(q, { vm.query.value = it }, "Search name, mobile or area")
                ChipRow { CustomerFilter.entries.forEach { f -> Chip(f.label, filter == f, { vm.filter.value = f }) } }
                ChipRow { CustomerSort.entries.forEach { s -> Chip(s.label, sort == s, { vm.sort.value = s }) } }
            }
            val s = st ?: return@Column
            LazyColumn(contentPadding = PaddingValues(Biz.pad, 6.dp, Biz.pad, 96.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s.list.isEmpty()) item { EmptyNote("No customers yet. Tap + Customer or create an order.") }
                items(s.list, key = { it.id }) { c -> CustomerRow(c) { onOpenCustomer(c.id) } }
            }
        }
        if (adding) {
            CustomerFormDialog(
                existing = null,
                findDuplicate = { phone ->
                    val norm = BusinessRepository.normalizePhone(phone)
                    if (norm == null) null else st?.list?.firstOrNull { it.phone == norm }
                },
                onReviewExisting = { dupId -> adding = false; onOpenCustomer(dupId) },
                onDismiss = { adding = false },
            ) { n, p, a, ad, no ->
                vm.addCustomer(n, p, a, ad, no) { adding = false }
            }
        }
    }
}

@Composable
private fun CustomerRow(c: CustomerView, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val fullAddr = listOf(c.address, c.area).filter { it.isNotBlank() }.joinToString(", ")
    Panel(onClick = onClick, contentPadding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    if (c.isRepeat) Pill("Repeat", Tone.Success) else if (c.totalOrders == 1) Pill("New", Tone.Info)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listOf(c.phone, c.area).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (fullAddr.isNotBlank()) {
                        IconButton(onClick = { ExternalApps.copyAddress(ctx, fullAddr) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.ContentCopy, "Copy address", modifier = Modifier.size(15.dp))
                        }
                    }
                }
                Text(
                    "${c.totalOrders} orders" + (c.lastOrderAt?.let { " · last ${fmtDate(it)}" } ?: "") +
                        (c.favourites.firstOrNull()?.let { " · likes ${it.first}" } ?: ""),
                    fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(rupees(c.totalSpentPaise), style = Biz.num, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (c.pendingBalancePaise > 0) Pill("Due ${rupees(c.pendingBalancePaise)}", Tone.Danger)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------ detail

data class CustomerDetailState(val customer: CustomerView?, val orders: List<OrderView>, val averageOrderPaise: Long)

@HiltViewModel
class CustomerDetailViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val holder: DraftHolder,
    handle: SavedStateHandle,
) : ViewModel() {
    private val id: Long = handle.get<Long>("customerId") ?: 0L
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    val state = repo.live.map { snap ->
        snap ?: return@map null
        val c = snap.customers.firstOrNull { it.id == id }
        val orders = snap.orders.filter { o -> c != null && (o.customerId == c.id || o.phone == c.phone) }.sortedByDescending { it.orderAt }
        val committed = orders.filter { it.status.isCommitted }
        CustomerDetailState(c, orders, if (committed.isEmpty()) 0 else committed.sumOf { it.totalPaise } / committed.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun save(name: String, phone: String, area: String, address: String, notes: String, done: () -> Unit) = viewModelScope.launch {
        try { repo.saveCustomer(id, name, phone, area, address, notes); msg.send("Customer saved"); done() }
        catch (e: BusinessValidationException) { msg.send(e.errors.joinToString(" ")) }
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        repo.deleteCustomer(id)
        done()
    }

    fun prepareOrder(c: CustomerView) {
        holder.draft = OrderDraft(customerName = c.name, phone = c.phone.removePrefix("+91"), area = c.area, address = c.address,
            orderAt = System.currentTimeMillis())
    }
}

@Composable
fun BizCustomerDetailScreen(
    onBack: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    onNewOrder: () -> Unit = {},
    vm: CustomerDetailViewModel = hiltViewModel(),
) {
    val st by vm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val c = st?.customer
    BizScaffold(
        title = c?.name ?: "Customer",
        subtitle = c?.let { "ID #${it.id} · ${it.phone} · Reg ${fmtDate(it.createdAt)}" },
        onBack = onBack,
        messages = vm.messages,
        actions = {
            if (c != null) {
                IconButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${c.phone}"))) }) { Icon(Icons.Filled.Call, "Call") }
                IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, "Edit customer") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete customer") }
            }
        },
    ) { pad ->
        val s = st ?: return@BizScaffold
        if (c == null) { EmptyNote("Customer not found.", Modifier.padding(pad)); return@BizScaffold }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(Biz.pad, 4.dp, Biz.pad, 24.dp),
            verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
            item {
                Panel(trailing = null) {
                    StatGrid(
                        listOf(
                            { m -> Stat("Orders", c.totalOrders.toString(), m, sub = "${c.deliveredOrders} delivered") },
                            { m -> Stat("Total spent", rupees(c.totalSpentPaise), m, sub = "avg ${rupees(s.averageOrderPaise)}") },
                            { m -> Stat("Balance due", rupees(c.pendingBalancePaise), m,
                                valueColor = if (c.pendingBalancePaise > 0) SkBrand.status.danger else SkBrand.status.success) },
                            { m -> Stat("First order", c.firstOrderAt?.let(::fmtDate) ?: "—", m) },
                            { m -> Stat("Last order", c.lastOrderAt?.let(::fmtDate) ?: "—", m) },
                            { m -> Stat("Registered", fmtDate(c.createdAt), m,
                                sub = if (c.isRepeat) "Repeat" else if (c.totalOrders == 1) "New" else "Saved") },
                        ),
                    )
                    if (c.favourites.isNotEmpty()) {
                        HDivider()
                        Text("Most ordered: " + c.favourites.joinToString(" · ") { "${it.first} ×${it.second}" }, fontSize = 14.sp)
                    }
                    if (c.area.isNotBlank() || c.address.isNotBlank()) {
                        HDivider()
                        val fullAddr = listOf(c.address, c.area).filter { it.isNotBlank() }.joinToString(" · ")
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(fullAddr, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { ExternalApps.copyAddress(ctx, fullAddr) }) {
                                Icon(Icons.Filled.ContentCopy, "Copy address", Modifier.size(19.dp))
                            }
                        }
                    }
                    if (c.notes.isNotBlank()) {
                        HDivider()
                        Text("Notes: ${c.notes}", fontSize = 14.sp)
                    }
                }
            }
            item { SectionLabel("Order history (${s.orders.size})") }
            if (s.orders.isEmpty()) item { EmptyNote("No orders yet.") }
            items(s.orders, key = { it.id }) { o -> OrderRow(o, onClick = { onOpenOrder(o.id) }) }
        }
        if (editing) {
            CustomerFormDialog(
                existing = c,
                findDuplicate = { null },
                onReviewExisting = {},
                onDismiss = { editing = false },
            ) { n, p, a, ad, no -> vm.save(n, p, a, ad, no) { editing = false } }
        }
        if (confirmDelete) {
            Confirm(
                title = "Delete customer?",
                text = "Delete ${c.name} (${c.phone})? Existing orders keep their saved customer name and number.",
                confirm = "Delete",
                danger = true,
                onConfirm = { confirmDelete = false; vm.delete(onBack) },
                onDismiss = { confirmDelete = false },
            )
        }
    }
}

@Composable
private fun CustomerFormDialog(
    existing: CustomerView?,
    findDuplicate: (String) -> CustomerView?,
    onReviewExisting: (Long) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone?.removePrefix("+91") ?: "") }
    var area by remember { mutableStateOf(existing?.area ?: "") }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    val ctx = LocalContext.current
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        ExternalApps.readPickedPhoneContact(ctx, uri)?.let { picked ->
            if (picked.name.isNotBlank()) name = picked.name
            if (picked.phone10.isNotBlank()) phone = picked.phone10
        }
    }
    val dup = if (existing == null) findDuplicate(phone) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(if (existing == null) "Add customer" else "Edit customer", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                }) {
                    Icon(Icons.Filled.Contacts, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Contacts", fontSize = 12.5.sp)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field(name, { name = it }, "Name *")
                Field(phone, { phone = ExternalApps.normalizePhone10(it) }, "Mobile *", keyboard = KeyboardType.Phone, prefix = "+91 ")
                if (dup != null) {
                    Notice(
                        "Existing customer found: ${dup.name} (${dup.phone})",
                        Tone.Warning,
                        action = { TextButton(onClick = { onReviewExisting(dup.id) }) { Text("Review") } },
                    )
                }
                Field(area, { area = it }, "Area")
                val areaQuick = remember { listOf("Maninagar", "Bopal", "Vastrapur", "Gota", "Ghatlodiya", "Navrangpura", "Satellite") }
                ChipRow {
                    areaQuick.forEach { a ->
                        Chip(a, area.equals(a, ignoreCase = true), { area = a })
                    }
                }
                Field(address, { address = it }, "Address", singleLine = false, minLines = 2)
                Field(notes, { notes = it }, "Notes", singleLine = false)
            }
        },
        confirmButton = { TextButton(enabled = dup == null, onClick = { onSave(name, phone, area, address, notes) }) { Text("Save", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
